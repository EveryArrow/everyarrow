-- Issue #72: synchronize canonical perch_dev reflected functions.
-- Only the product-owned perch schema is packaged; ea_database change-capture functions are internal-only.

-- schema: perch
-- object_name: create_environment
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.create_environment(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    var_name varchar := trim(params->>'name');
begin

    if exists(select *
                from perch.environment e
                where lower(e.name) = lower(var_name)) then
        raise exception 'An environment with this name already exists.';
    end if;

    insert into perch.environment ("name") values (var_name);

    if found != true then
        raise exception 'Could not create environment.';
    else
        return '{"success": true}';
    end if;
end
$function$;

-- schema: perch
-- object_name: create_group_and_jobs
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.create_group_and_jobs(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    -- Group fields
    var_group_name varchar := trim(params->>'group_name');
    var_application_name varchar := trim(params->>'application_name');
    var_system_name varchar := trim(params->>'system_name');
    var_description varchar := trim(params->>'description');
    var_environment varchar := trim(params->>'environment');
    var_enabled boolean := coalesce(cast(params->>'enabled' as boolean), false);
    var_created_at timestamp without time zone := localtimestamp;
    var_group_id uuid;
    var_customer_id uuid := cast(params->>'customer_id' as uuid);

    -- Job fields
    var_names text[] := ARRAY(SELECT json_array_elements_text(params->'job_names'));
    var_job_id uuid;
    job_list jsonb := '[]'::jsonb;
    var_name varchar;
BEGIN
    -- Check if group already exists
    IF EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        WHERE iu.customer_id = var_customer_id
        AND iu.name = var_group_name
        AND lower(iu.type) = 'g'
    ) THEN
        RAISE EXCEPTION 'A group with this name already exists.';
    END IF;

    -- Insert group
    INSERT INTO perch.instrument_unit (
        customer_id, name, application_name, system_name, description,
        enabled, created_at, type, environment_id
    )
    VALUES (
        var_customer_id, var_group_name, var_application_name, var_system_name, var_description,
        var_enabled, var_created_at, 'g',
        (SELECT id
         FROM perch.environment e
         WHERE lower(e."name") = lower(var_environment))
    )
    RETURNING id INTO var_group_id;

    IF var_group_id IS NULL THEN
        RAISE EXCEPTION 'Could not create group.';
    END IF;

    -- Now create jobs under this group
    FOREACH var_name IN ARRAY var_names LOOP
        var_name := trim(var_name);

        -- Ensure no duplicate job name in same group
        IF EXISTS (
            SELECT 1
            FROM perch.instrument_unit iu
            WHERE iu.customer_id = var_customer_id
            AND iu.parent_id = var_group_id
            AND iu.name = var_name
            AND lower(iu.type) = 'j'
        ) THEN
            RAISE EXCEPTION 'A job with name "%" already exists in the group.', var_name;
        END IF;

        INSERT INTO perch.instrument_unit (
            customer_id, name, application_name, system_name, description,
            enabled, created_at, type, parent_id, environment_id
        )
        VALUES (
            var_customer_id, var_name, var_application_name, var_system_name, var_description,
            var_enabled, var_created_at, 'j', var_group_id,
            (SELECT id
             FROM perch.environment e
             WHERE lower(e."name") = lower(var_environment))
        )
        RETURNING id INTO var_job_id;

        IF var_job_id IS NULL THEN
            RAISE EXCEPTION 'Could not create job "%".', var_name;
        END IF;

        job_list := job_list || jsonb_build_object('name', var_name, 'job_id', var_job_id);
    END LOOP;

    RETURN json_build_object(
        'group_id', var_group_id,
        'jobs', job_list
    );
END
$function$;

-- schema: perch
-- object_name: delete_environment
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.delete_environment(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    affected_rows integer;
    var_id int := cast(params->>'id' as int);
begin

    with result as (delete from perch.environment e
                    where e.id = var_id
                      returning 1)
    select into affected_rows count(result.*)  from result;

--     checking if operation was successful or not
    if affected_rows != 1 then
        raise exception 'Could not delete environment.';
    else
        return '{"success": true}';
    end if;
end
$function$;

-- schema: perch
-- object_name: delete_job
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.delete_job(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    affected_rows integer;
    job_id uuid := cast(params->>'job_id' as uuid);
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
BEGIN
    -- Ensure the job exists and belongs to the customer
    IF NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        WHERE iu.id = job_id
        AND iu.customer_id = var_customer_id
        AND lower(iu.type) = 'j'
    ) THEN
        RAISE EXCEPTION 'Job does not exist.';
    END IF;

    -- Delete the job
    WITH result AS (
        DELETE FROM perch.instrument_unit iu
        WHERE iu.id = job_id
        RETURNING 1
    )
    SELECT INTO affected_rows count(result.*) FROM result;

    -- Check if the operation was successful or not
    IF affected_rows != 1 THEN
        RAISE EXCEPTION 'Could not delete job.';
    ELSE
        RETURN '{"success": true}';
    END IF;
END
$function$;

-- schema: perch
-- object_name: delete_task
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.delete_task(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    affected_rows integer;
    task_id uuid := cast(params->>'task_id' as uuid);
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
BEGIN
    -- Ensure the task exists and belongs to the customer
    IF NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        WHERE iu.id = task_id
        AND iu.customer_id = var_customer_id
        AND lower(iu.type) = 't'
    ) THEN
        RAISE EXCEPTION 'Task does not exist.';
    END IF;


    -- Delete the task
    WITH result AS (
        DELETE FROM perch.instrument_unit iu
        WHERE iu.id = task_id
        RETURNING 1
    )
    SELECT INTO affected_rows count(result.*) FROM result;

    -- Check if the operation was successful or not
    IF affected_rows != 1 THEN
        RAISE EXCEPTION 'Could not delete task.';
    ELSE
        RETURN '{"success": true}';
    END IF;
END
$function$;

-- schema: perch
-- object_name: get_instrument_units_last_executions
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_instrument_units_last_executions(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    result_json jsonb;
       id_list UUID[];
begin
    SELECT ARRAY_AGG(elem::UUID)
      INTO id_list
      FROM json_array_elements_text(params->'ids') AS elem;

    -- Unified query with conditional group_id filtering
    SELECT jsonb_agg(
        jsonb_build_object(
            'ids', iu.id,
            'start_time', ie.start_time
        )
    )
    INTO result_json
    from perch.instrument_unit iu
    join perch.instrument_execution ie on ie.instrument_unit_id = iu.id
    where iu.id = any(id_list);

    IF result_json IS NULL THEN
        RETURN '[]';
    ELSE
        RETURN result_json;
    END IF;
END
$function$;

-- schema: perch
-- object_name: get_job_executions
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_job_executions(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    var_job_id uuid := cast(params->>'job_id' as uuid);
    result_json_string varchar;
begin
    select into
    result_json_string
    json_agg(sq1.*)
    from (select ie.id as "job_execution_id", ie.start_time, ie.runtime_env,
          ie.end_time, ie.exception, ie.custom_json_object, ie.parent_id
         from perch.instrument_execution ie
         where ie.instrument_unit_id = var_job_id) sq1;

    if result_json_string is null then
        return '[]';
    else
        return result_json_string;
    end if;
end
$function$;

-- schema: perch
-- object_name: get_rows_processed_in_group_execution
-- source_database: perch_dev
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_rows_processed_in_group_execution()
 RETURNS bigint
 LANGUAGE plpgsql
AS $function$
declare
    rows_processed bigint;
begin
     return rows_processed;
end
$function$;

-- schema: perch
-- object_name: get_rows_processed_in_job_execution
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_rows_processed_in_job_execution(params json)
 RETURNS bigint
 LANGUAGE plpgsql
AS $function$
declare
    var_customer_id uuid := (params->>'customer_id')::uuid;
    var_job_execution_id uuid := (params->>'job_execution_id')::uuid;
begin
    return (select (select coalesce(sum((iej.custom_json_object->'statistics'->>'Rows processed')::int), 0)
                    from perch.instrument_execution iej
                    where iej.id = var_job_execution_id
                    and iej.customer_id = var_customer_id)
                    +
                    (select coalesce(sum((iet.custom_json_object->'statistics'->>'Rows processed')::int), 0)
                    from perch.instrument_execution iet
                    where (iet.custom_json_object->>'jobExecutionId')::uuid = var_job_execution_id
                    and iej.customer_id = var_customer_id)
                );
end
$function$;

-- schema: perch
-- object_name: get_running_jobs
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_running_jobs(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    result_json_string varchar;
    var_environment varchar := trim(params->>'environment');
begin


    select into
    result_json_string
    json_agg(sq1.*)
    from (select iu.name, ie.start_time
        from perch.instrument_unit iu,
        perch.instrument_execution ie,
        perch.environment e
        where ie.instrument_unit_id = iu.id
        and iu.environment_id = e.id
        and ie.end_time is null
        and lower(e."name") = lower(var_environment)
        group by iu.name, ie.start_time
        order by ie.start_time) sq1;

    if result_json_string is null then
        return '[]';
    else
        return result_json_string;
    end if;
end
$function$;

-- schema: perch
-- object_name: get_task
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_task(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    var_task_id uuid := cast(params->>'task_id' as uuid);
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
    result_json_string varchar;
BEGIN

    SELECT INTO result_json_string
    json_build_object(
        'task_id', iu.id,
        'name', iu.name,
        'application_name', iu.application_name,
        'system_name', iu.system_name,
        'description', iu.description,
        'environment', e."name",
        'enabled', iu.enabled,
        'created_at', iu.created_at,
        'updated_at', iu.updated_at,
        'customer_id', iu.customer_id,
        'job_id', iu.parent_id
    )::varchar
    FROM perch.instrument_unit iu
    JOIN perch.environment e ON iu.environment_id = e.id
    WHERE iu.id = var_task_id
    AND iu.customer_id = var_customer_id
    AND lower(iu.type) = 't';

    IF result_json_string IS NULL THEN
        RAISE EXCEPTION 'No task found with specified id.';
    ELSE
        RETURN result_json_string;
    END IF;
END
$function$;

-- schema: perch
-- object_name: get_task_executions
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_task_executions(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    var_task_id uuid := cast(params->>'task_id' AS uuid);
    var_can_view boolean;
    var_existing_task_id uuid;
    result_json_string varchar;
BEGIN

    -- Check if the user has permission to view the task and if the task exists
    SELECT INTO
        var_can_view, var_existing_task_id
        iu_task.id
    FROM
        perch.instrument_unit iu_task,
        perch.instrument_execution ie,
        perch.instrument_unit iu_job
    WHERE
        iu_task.parent_id = ie.id
        AND ie.instrument_unit_id = iu_job.id
        AND uiu.instrument_unit_id = iu_job.id
        AND LOWER(iu_job.type) = 'j'
        AND LOWER(iu_task.type) = 't'
        AND iu.customer_id = (params->>'customer_id')::uuid
        AND iu_task.id = var_task_id;

    -- Handle cases where the task does not exist or the user does not have permission
    IF var_existing_task_id IS NULL THEN
        RAISE EXCEPTION 'No task found with specified task id.';
    ELSIF var_can_view != true THEN
        RAISE EXCEPTION 'You do not have the permission to view executions of this task.';
    END IF;

    -- Retrieve the task execution details and convert them to JSON
    SELECT INTO
        result_json_string
        json_agg(sq1.*)
    FROM (
        SELECT
            ie.id AS "task_execution_id",
            ie.start_time,
            ie.runtime_env,
            ie.end_time,
            ie.exception,
            ie.custom_json_object
        FROM
            perch.instrument_execution ie
        WHERE
            ie.instrument_unit_id = var_task_id
    ) sq1;

    -- Return the JSON result
    IF result_json_string IS NULL THEN
        RETURN '[]';
    ELSE
        RETURN result_json_string;
    END IF;
END
$function$;

-- schema: perch
-- object_name: get_user_jobs
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_user_jobs(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    result_json_string varchar;
    inp_user_id uuid := cast(params->>'id' as uuid);
    var_environment varchar := trim(params->>'environment');
    requesting_user_id uuid;
begin
    requesting_user_id := public.get_user_id(params->>'auth_provider_id');

    select into result_json_string
    json_agg(sq.*)::varchar
    from (select uiu.instrument_unit_id as "job_id", iu.name as "name"
            from perch.instrument_unit iu,
              perch.environment e
            where iu.environment_id = e.id
            and lower(e."name") = lower(var_environment)
              and uiu.customer_id = inp_user_id) sq;

--     checking empty
    if result_json_string is null then
        return '[]';
    else
        return result_json_string;
    end if;
end
$function$;

-- schema: perch
-- object_name: import_executions
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.import_executions(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    var_executions json := cast(params->>'executions' as json);
    var_customer_id uuid;
    var_job json;
    var_job_execution json;
    var_task json;
    var_task_execution json;
    var_job_id uuid;
    var_job_execution_id uuid;
    var_task_id uuid;
begin

    var_customer_id := (params->>'customer_id')::uuid;

    for var_job in select * from json_array_elements(var_executions)
    loop
        select into
        var_job_id
        iu.id
        from perch.instrument_unit iu
        where iu.name = var_job->>'name'
        and iu.customer_id = var_customer_id;

        for var_job_execution in select * from json_array_elements(var_job->'executions')
        loop
            insert into perch.instrument_execution (instrument_unit_id, start_time, end_time, runtime_env,
                                                    exception, custom_json_object)
            values (var_job_id, cast(var_job_execution->>'start_time' as timestamp without time zone),
                   cast(var_job_execution->>'end_time' as timestamp without time zone),
                   var_job_execution->>'runtime_env', var_job_execution->>'exception',
                    var_job_execution->'custom_json_object')
            returning id into var_job_execution_id;

            for var_task in select * from json_array_elements(var_job_execution->'tasks')
            loop
                insert into perch.instrument_unit (customer_id, name, description, type, parent_id)
                values (var_customer_id, var_task->>'name', var_task->>'description', 't', var_job_execution_id)
                returning id into var_task_id;

                for var_task_execution in select * from json_array_elements(var_task->'executions')
                loop
                    insert into perch.instrument_execution (instrument_unit_id, start_time, end_time, runtime_env,
                                                    exception, custom_json_object)
                    values (var_task_id, cast(var_task_execution->>'start_time' as timestamp without time zone),
                           cast(var_task_execution->>'end_time' as timestamp without time zone),
                           var_task_execution->>'runtime_env', var_task_execution->>'exception',
                            var_task_execution->'custom_json_object');
                end loop;

            end loop;

        end loop;

    end loop;

    return '{"success": true}';
end
$function$;

-- schema: perch
-- object_name: merge_job_custom_json_object
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.merge_job_custom_json_object(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    var_execution_id uuid := cast(params->>'execution_id' as uuid);
    var_custom_json_object jsonb := params->'custom_json_object';
BEGIN
    -- Check if the job execution exists
    IF NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        JOIN perch.instrument_execution ie ON ie.instrument_unit_id = iu.id
        WHERE ie.id = var_execution_id
        AND iu.type = 'j'
    ) THEN
        RAISE EXCEPTION 'No job execution found for the specified id %', var_execution_id;
    END IF;

    -- Update the custom_json_object
    UPDATE perch.instrument_execution
    SET custom_json_object = COALESCE(custom_json_object::jsonb, '{}'::jsonb) || var_custom_json_object
    WHERE id = var_execution_id;

    -- Return a JSON object indicating success
    RETURN '{"success": true}';
END;
$function$;

-- schema: perch
-- object_name: submit_job
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.submit_job(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    var_customer_id uuid;
    var_job_execution json;
    var_task json;
    var_task_execution json;
    var_job_id uuid;
    var_job_execution_id uuid;
    var_task_id uuid;
begin

    var_customer_id := (params->>'customer_id')::uuid;

    select into
    var_job_id
    iu.id
    from perch.instrument_unit iu
    where iu.name = params->>'name'
    and iu.customer_id = var_customer_id;

    if var_job_id is null then
        raise exception 'No job found with specified name.';
    end if;

    if params->'executions' is null then
        raise exception 'No executions provided for job %.', params->>'name';
    end if;

    for var_job_execution in select * from json_array_elements(params->'executions')
    loop
        insert into perch.instrument_execution (instrument_unit_id, start_time, end_time, runtime_env,
                                                exception, custom_json_object, customer_id)
        values (var_job_id, cast(var_job_execution->>'start_time' as timestamp without time zone),
               cast(var_job_execution->>'end_time' as timestamp without time zone),
               var_job_execution->>'runtime_env', var_job_execution->>'exception',
                var_job_execution->'custom_json_object', var_customer_id)
        returning id into var_job_execution_id;

        if var_job_execution->'tasks' is not null then
            for var_task in select * from json_array_elements(var_job_execution->'tasks')
            loop
                insert into perch.instrument_unit (customer_id, name, description, type, parent_id)
                values (var_customer_id, var_task->>'name', var_task->>'description', 't', var_job_execution_id)
                returning id into var_task_id;

                if var_task->'executions' is not null then
                    for var_task_execution in select * from json_array_elements(var_task->'executions')
                    loop
                        insert into perch.instrument_execution (instrument_unit_id, start_time, end_time, runtime_env,
                                                        exception, custom_json_object, customer_id)
                        values (var_task_id, cast(var_task_execution->>'start_time' as timestamp without time zone),
                               cast(var_task_execution->>'end_time' as timestamp without time zone),
                               var_task_execution->>'runtime_env', var_task_execution->>'exception',
                                var_task_execution->'custom_json_object', var_customer_id);
                    end loop;
                end if;

            end loop;
        end if;

    end loop;


    return '{"success": true}';
end
$function$;

-- schema: perch
-- object_name: update_environment
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.update_environment(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    var_id int := cast((params->>'id') as int);
    var_name varchar := trim(params->>'name');
begin
    if exists(select *
                from perch.environment e
                where e.id != var_id
                and lower(e.name) = lower(var_name)) then
        raise exception 'An environment with this name already exists.';
    end if;

    update perch.environment
    set "name" = var_name
    where id = var_id;

    if found != true then
        raise exception 'Could not update environment.';
    else
        return '{"success": true}';
    end if;
end
$function$;

-- schema: perch
-- object_name: update_instrument_execution_error
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.update_instrument_execution_error(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    -- parse inputs
    v_execution_id uuid := (params->>'instrument_execution_id')::uuid;
    v_error        text := trim(params->>'error_message');
    v_now          timestamp without time zone := localtimestamp;
BEGIN
    -- input validation
    IF v_execution_id IS NULL THEN
        RAISE EXCEPTION 'Parameter "instrument_execution_id" is required and must be a valid UUID.';
    END IF;

    -- ensure the execution exists
    PERFORM 1
      FROM perch.instrument_execution
     WHERE id = v_execution_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Instrument execution with id % does not exist.', v_execution_id;
    END IF;

    -- perform the update
    UPDATE perch.instrument_execution
       SET exception = v_error
         , end_time  = COALESCE(end_time, v_now)
     WHERE id = v_execution_id;

    -- double-check update succeeded
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Failed to update exception for instrument execution %.', v_execution_id;
    END IF;

    -- all done!
    RETURN json_build_object('success', true);
END;
$function$;

-- schema: perch
-- object_name: update_task
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.update_task(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    var_task_id uuid := cast(params->>'task_id' as uuid);
    var_name varchar := trim(params->>'name');
    var_application_name varchar := trim(params->>'application_name');
    var_system_name varchar := trim(params->>'system_name');
    var_description varchar := trim(params->>'description');
    var_environment varchar := trim(params->>'environment');
    var_enabled boolean := cast(params->>'enabled' as boolean);
    var_updated_at timestamp without time zone := localtimestamp;
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
    var_job_id uuid;
BEGIN

    -- Retrieve the job_id (parent_id) of the existing task (it may be NULL if no job is assigned)
    SELECT parent_id INTO var_job_id
    FROM perch.instrument_unit
    WHERE id = var_task_id;

    -- Check if a task with the new name already exists, considering job context
    IF var_job_id IS NOT NULL THEN
        -- If the task has a job, check if a task with the same name already exists within that job
        IF EXISTS (
            SELECT 1
            FROM perch.instrument_unit iu
            WHERE iu.id != var_task_id
            AND lower(iu.name) = lower(var_name)
            AND iu.customer_id = var_customer_id
            AND iu.parent_id = var_job_id
            AND lower(iu.type) = 't'
        ) THEN
            RAISE EXCEPTION 'A task with this name already exists in the specified job.';
        END IF;
    ELSE
        -- If task does not have a job, check for duplicates without a job for the customer
        IF EXISTS (
            SELECT 1
            FROM perch.instrument_unit iu
            WHERE iu.id != var_task_id
            AND lower(iu.name) = lower(var_name)
            AND iu.customer_id = var_customer_id
            AND iu.parent_id IS NULL
            AND lower(iu.type) = 't'
        ) THEN
            RAISE EXCEPTION 'A task with this name already exists without a job for the customer.';
        END IF;
    END IF;

    -- Update the task details
    UPDATE perch.instrument_unit
    SET
        name = var_name,
        application_name = var_application_name,
        system_name = var_system_name,
        description = var_description,
        environment_id = (SELECT id FROM perch.environment e WHERE lower(e."name") = lower(var_environment)),
        enabled = var_enabled,
        updated_at = var_updated_at
    WHERE id = var_task_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Could not update task.';
    ELSE
        RETURN '{"success": true}';
    END IF;
END
$function$;

-- Restored forward-delivery policy for existing installations. These functions
-- are canonical reflected Perch contracts but are not part of the current
-- Console registry. Do not replace newer registered Perch definitions here.
DO $runtime_function_access$
DECLARE
    function_identity regprocedure;
BEGIN
    FOREACH function_identity IN ARRAY ARRAY[
        'perch.create_environment(json)'::regprocedure,
        'perch.create_group_and_jobs(json)'::regprocedure,
        'perch.delete_environment(json)'::regprocedure,
        'perch.delete_job(json)'::regprocedure,
        'perch.delete_task(json)'::regprocedure,
        'perch.get_instrument_units_last_executions(json)'::regprocedure,
        'perch.get_job_executions(json)'::regprocedure,
        'perch.get_rows_processed_in_group_execution()'::regprocedure,
        'perch.get_rows_processed_in_job_execution(json)'::regprocedure,
        'perch.get_running_jobs(json)'::regprocedure,
        'perch.get_task(json)'::regprocedure,
        'perch.get_task_executions(json)'::regprocedure,
        'perch.get_user_jobs(json)'::regprocedure,
        'perch.import_executions(json)'::regprocedure,
        'perch.merge_job_custom_json_object(json)'::regprocedure,
        'perch.submit_job(json)'::regprocedure,
        'perch.update_environment(json)'::regprocedure,
        'perch.update_instrument_execution_error(json)'::regprocedure,
        'perch.update_task(json)'::regprocedure
    ]
    LOOP
        EXECUTE format('REVOKE EXECUTE ON FUNCTION %s FROM PUBLIC', function_identity);
        EXECUTE format('GRANT EXECUTE ON FUNCTION %s TO ea_runtime', function_identity);
    END LOOP;

    FOR function_identity IN
        SELECT procedure.oid::regprocedure
        FROM pg_catalog.pg_proc AS procedure
        JOIN pg_catalog.pg_namespace AS namespace
          ON namespace.oid = procedure.pronamespace
        WHERE namespace.nspname = 'perch'
          AND procedure.proname = ANY (ARRAY[
              'create_environment',
              'create_group_and_jobs',
              'delete_environment',
              'delete_job',
              'delete_task',
              'get_instrument_units_last_executions',
              'get_job_executions',
              'get_rows_processed_in_job_execution',
              'get_running_jobs',
              'get_task',
              'get_task_executions',
              'get_user_jobs',
              'import_executions',
              'merge_job_custom_json_object',
              'submit_job',
              'update_environment',
              'update_instrument_execution_error',
              'update_task'
          ])
          AND procedure.pronargs = 1
          AND procedure.proargtypes[0] = 'json'::regtype::oid
    LOOP
        EXECUTE format('ALTER FUNCTION %s SECURITY DEFINER', function_identity);
        EXECUTE format(
            'ALTER FUNCTION %s SET search_path TO perch, public',
            function_identity
        );
    END LOOP;
END
$runtime_function_access$;

DO $validation$
DECLARE
    missing_functions text;
BEGIN
    SELECT string_agg(required.function_identity, ', ' ORDER BY required.function_identity)
    INTO missing_functions
    FROM unnest(ARRAY[
        'perch.create_environment(json)',
        'perch.create_group_and_jobs(json)',
        'perch.delete_environment(json)',
        'perch.delete_job(json)',
        'perch.delete_task(json)',
        'perch.get_instrument_units_last_executions(json)',
        'perch.get_job_executions(json)',
        'perch.get_rows_processed_in_group_execution()',
        'perch.get_rows_processed_in_job_execution(json)',
        'perch.get_running_jobs(json)',
        'perch.get_task(json)',
        'perch.get_task_executions(json)',
        'perch.get_user_jobs(json)',
        'perch.import_executions(json)',
        'perch.merge_job_custom_json_object(json)',
        'perch.submit_job(json)',
        'perch.update_environment(json)',
        'perch.update_instrument_execution_error(json)',
        'perch.update_task(json)'
    ]) AS required(function_identity)
    WHERE to_regprocedure(required.function_identity) IS NULL;

    IF missing_functions IS NOT NULL THEN
        RAISE EXCEPTION 'Canonical Perch function restoration incomplete: %',
            missing_functions;
    END IF;

    IF EXISTS (
        SELECT 1
        FROM unnest(ARRAY[
            'perch.create_environment(json)',
            'perch.create_group_and_jobs(json)',
            'perch.delete_environment(json)',
            'perch.delete_job(json)',
            'perch.delete_task(json)',
            'perch.get_instrument_units_last_executions(json)',
            'perch.get_job_executions(json)',
            'perch.get_rows_processed_in_group_execution()',
            'perch.get_rows_processed_in_job_execution(json)',
            'perch.get_running_jobs(json)',
            'perch.get_task(json)',
            'perch.get_task_executions(json)',
            'perch.get_user_jobs(json)',
            'perch.import_executions(json)',
            'perch.merge_job_custom_json_object(json)',
            'perch.submit_job(json)',
            'perch.update_environment(json)',
            'perch.update_instrument_execution_error(json)',
            'perch.update_task(json)'
        ]) AS required(function_identity)
        WHERE NOT has_function_privilege(
            'ea_runtime',
            required.function_identity,
            'EXECUTE'
        )
    ) THEN
        RAISE EXCEPTION 'ea_runtime is missing restored Perch function access';
    END IF;
END
$validation$;
