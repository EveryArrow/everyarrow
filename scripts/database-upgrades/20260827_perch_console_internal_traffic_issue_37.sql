-- Forward-only correction for EveryArrow/ea-internals#37.
-- The console is an authoritative internal-traffic identity, and omitted
-- hide_internal_traffic parameters must use the secure product default.
DO $migration$
DECLARE
    v_function_name text;
    v_definition text;
    v_updated text;
    v_default_false constant text :=
        'NULLIF(params->>''hide_internal_traffic'', '''')::boolean, false';
    v_default_true constant text :=
        'NULLIF(params->>''hide_internal_traffic'', '''')::boolean, true';
    v_execution_filter constant text :=
        'AND (NOT v_hide_internal OR execution.traffic_classification <> ''platform_internal'')';
    v_console_execution_filter constant text :=
        'AND (NOT v_hide_internal OR lower(trim(unit_row.application_name)) IS DISTINCT FROM ''everyarrow-console'')' || E'\n      ' ||
        'AND (NOT v_hide_internal OR execution.traffic_classification <> ''platform_internal'')';
    v_environment_filter constant text :=
        'AND (v_environment IS NULL OR lower(environment_row.name) = lower(v_environment))';
    v_console_unit_filter constant text :=
        'AND (v_environment IS NULL OR lower(environment_row.name) = lower(v_environment))' || E'\n          ' ||
        'AND (NOT v_hide_internal OR lower(trim(unit_row.application_name)) IS DISTINCT FROM ''everyarrow-console'')';
BEGIN
    FOREACH v_function_name IN ARRAY ARRAY[
        'perch.get_job_executions_count(json)',
        'perch.get_jobs_success_rate(json)',
        'perch.get_jobs_with_most_errors(json)'
    ] LOOP
        SELECT pg_get_functiondef(v_function_name::regprocedure)
        INTO v_definition;

        v_updated := replace(v_definition, v_default_false, v_default_true);
        IF position('everyarrow-console' IN v_updated) = 0 THEN
            v_updated := replace(
                v_updated,
                v_execution_filter,
                v_console_execution_filter
            );
        END IF;

        IF position(v_default_true IN v_updated) = 0
           OR position('everyarrow-console' IN v_updated) = 0 THEN
            RAISE EXCEPTION 'Could not apply the Perch console filter to %', v_function_name;
        END IF;
        IF v_updated IS DISTINCT FROM v_definition THEN
            EXECUTE v_updated;
        END IF;
    END LOOP;

    FOREACH v_function_name IN ARRAY ARRAY[
        'perch.get_latest_job_executions(json)',
        'perch.get_operations_hierarchy(json)'
    ] LOOP
        SELECT pg_get_functiondef(v_function_name::regprocedure)
        INTO v_definition;

        v_updated := replace(v_definition, v_default_false, v_default_true);
        IF position('everyarrow-console' IN v_updated) = 0 THEN
            v_updated := replace(
                v_updated,
                v_environment_filter,
                v_console_unit_filter
            );
        END IF;

        IF position(v_default_true IN v_updated) = 0
           OR position('everyarrow-console' IN v_updated) = 0 THEN
            RAISE EXCEPTION 'Could not apply the Perch console filter to %', v_function_name;
        END IF;
        IF v_updated IS DISTINCT FROM v_definition THEN
            EXECUTE v_updated;
        END IF;
    END LOOP;
END
$migration$;
