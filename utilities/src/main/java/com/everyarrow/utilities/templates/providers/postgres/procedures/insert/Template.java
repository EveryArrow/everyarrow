/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.templates.providers.postgres.procedures.insert;

/*The following prompt was used to generate this template

Prompt:

Design a generic, efficient INSERT stored procedure for PostgreSQL that accepts a single JSON parameter and returns a JSON result. The procedure should work for any table by substituting tokens based on JDBC metadata. The key requirements are:

Input Handling:

Accept a JSON parameter (p_data) that can be a single object or an array of objects.

If the input is not an array, wrap it in a JSON array.

Enforce a maximum of 1000 rows per batch.

Set-Based Insert Preserving Field Presence:

Use a set-based approach instead of row-by-row looping.

Keep each original JSON object alongside its typed record so omission and explicit null remain distinct.

In the FROM clause, provide an alias with a record type definition:

sql
Copy
FROM json_array_elements(v_rows) AS supplied(value)
CROSS JOIN LATERAL json_to_record(supplied.value) AS x(${COLUMN_TYPES})
This alias defines the column names and their data types (e.g., col1 text, col2 uuid, created_at timestamptz, updated_at timestamptz), allowing PostgreSQL to cast JSON string values into the proper types.

Column Substitution:

Use tokens such as ${TABLE_NAME}, ${TABLE_IDENTIFIER}, ${COLUMN_NAMES}, ${COLUMN_SELECT_VALUES}, and ${COLUMN_TYPES}.

${TABLE_NAME} will be replaced with the target table’s name.

${TABLE_IDENTIFIER} will be replaced with the quoted SQL relation identifier.

${COLUMN_NAMES} is a comma-separated list of columns to insert.

${COLUMN_SELECT_VALUES} uses field presence to apply metadata defaults only to omitted inputs.

${COLUMN_TYPES} defines the typed record for json_to_record (including column names and PostgreSQL data types).

Output:

Return a JSON object on success. Validation and database failures propagate as PostgreSQL exceptions.

 */

public class Template {

    final String template = """
    CREATE OR REPLACE FUNCTION @x:scalar(text=TABLE_NAME)_insert(p_data JSON)
       RETURNS JSON AS $$
       DECLARE
           v_rows JSON;
           v_count INT;
           v_written JSONB;
           v_parent_deleted BOOLEAN;
       BEGIN
           -- Wrap input in an array if it's not already an array.
           IF json_typeof(p_data) <> 'array' THEN
               v_rows := json_build_array(p_data);
           ELSE
               v_rows := p_data;
           END IF;
          
           -- Check maximum number of rows.
           SELECT json_array_length(v_rows) INTO v_count;
           IF v_count > 1000 THEN
               RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Maximum 1000 rows allowed.';
           END IF;
           IF v_rows IS NULL OR v_count = 0 OR EXISTS (
               SELECT 1 FROM json_array_elements(v_rows) AS supplied(value)
               WHERE json_typeof(supplied.value) IS DISTINCT FROM 'object'
           ) THEN
               RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'At least one object record is required.';
           END IF;
          
           @x:scalar(text=LIFECYCLE_VALIDATION)
           IF EXISTS (SELECT 1 FROM json_array_elements(v_rows) AS supplied(value),
                      LATERAL json_object_keys(supplied.value) AS fields(name)
                      WHERE NOT (fields.name = ANY (@x:scalar(text=INPUT_COLUMNS)))) THEN
               RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Input contains an unsupported insert field.';
           END IF;

           -- Preserve each original object while converting its supplied values to column types.
           WITH inserted AS (INSERT INTO @x:scalar(text=TABLE_IDENTIFIER) @x:scalar(text=INSERT_COLUMN_LIST)
           SELECT @x:scalar(text=COLUMN_SELECT_VALUES)
           FROM json_array_elements(v_rows) AS supplied(value)
           @x:scalar(text=RECORD_CONVERSION)
           RETURNING *) SELECT COALESCE(jsonb_agg(to_jsonb(inserted)), '[]'::jsonb) INTO v_written FROM inserted;
           @x:scalar(text=PARENT_VALIDATION)
          
           RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
       END;
       $$ LANGUAGE plpgsql;
    """;


    public static String getTemplate() {
        return new Template().template;
    }

    static final String LIFECYCLE_VALIDATION = """
            IF EXISTS (SELECT 1 FROM json_array_elements(v_rows) AS supplied(value)
                       WHERE supplied.value::jsonb ? %s OR supplied.value::jsonb ? %s) THEN
                RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Insert cannot set deletion lifecycle fields.';
            END IF;
            """;




}
