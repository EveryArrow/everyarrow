package com.everyarrow.utilities.templates.providers.postgres.procedures;

final class TemplateParentReference {
    private TemplateParentReference() { }
    static final String CHECK = """
            FOR v_parent_deleted IN
                SELECT parent.%s FROM %s AS parent
                JOIN jsonb_populate_recordset(NULL::%s, v_written) AS child ON %s
                ORDER BY %s FOR SHARE OF parent
            LOOP
                IF v_parent_deleted THEN
                    RAISE EXCEPTION USING ERRCODE = '23503', MESSAGE = 'Cannot reference a soft-deleted parent.';
                END IF;
            END LOOP;
            """;
}
