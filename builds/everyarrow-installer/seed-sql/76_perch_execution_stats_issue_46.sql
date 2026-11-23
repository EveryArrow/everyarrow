\set ON_ERROR_STOP on

BEGIN;

DO $migration$
DECLARE
    existing_primary_key text;
BEGIN
    SELECT pg_get_constraintdef(oid, true)
    INTO existing_primary_key
    FROM pg_constraint
    WHERE conrelid = 'perch.instrument_unit'::regclass
      AND contype = 'p';

    IF existing_primary_key IS NULL THEN
        ALTER TABLE perch.instrument_unit
            ADD CONSTRAINT instrument_unit_pk PRIMARY KEY (id);
    ELSIF existing_primary_key <> 'PRIMARY KEY (id)' THEN
        RAISE EXCEPTION 'perch.instrument_unit has unexpected primary key: %', existing_primary_key;
    END IF;
END;
$migration$;

DO $migration$
DECLARE
    target_function regprocedure;
    function_definition text;
    updated_definition text;
    customer_predicate constant text := 'unit_row.customer_id = (params->>''customer_id'')::uuid';
    execution_customer_scope constant text := 'execution.customer_id =';
    execution_customer_predicate constant text := 'execution.customer_id = (params->>''customer_id'')::uuid';
BEGIN
    FOREACH target_function IN ARRAY ARRAY[
        'perch.get_job_executions_count(json)'::regprocedure,
        'perch.get_jobs_success_rate(json)'::regprocedure,
        'perch.get_jobs_with_most_errors(json)'::regprocedure,
        'perch.get_latest_job_executions(json)'::regprocedure
    ] LOOP
        SELECT pg_get_functiondef(target_function::oid)
        INTO function_definition;

        IF position(execution_customer_scope IN function_definition) > 0 THEN
            CONTINUE;
        END IF;

        IF position(customer_predicate IN function_definition) = 0 THEN
            RAISE EXCEPTION 'Cannot locate customer scope in function %', target_function;
        END IF;

        updated_definition := replace(
            function_definition,
            customer_predicate,
            customer_predicate || E'\n      AND ' || execution_customer_predicate
        );

        EXECUTE updated_definition;
    END LOOP;
END;
$migration$;

COMMIT;
