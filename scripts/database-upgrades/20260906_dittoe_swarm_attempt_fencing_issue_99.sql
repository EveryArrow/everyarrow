\set ON_ERROR_STOP on

BEGIN;

DO $migration$
BEGIN
    IF to_regprocedure('pipeline.update_pipeline_status_before_claim_issue_99(json)') IS NULL
       AND position('stale_pipeline_execution' IN
        pg_get_functiondef('pipeline.update_pipeline_status(json)'::regprocedure)) = 0 THEN
        ALTER FUNCTION pipeline.update_pipeline_status(json)
            RENAME TO update_pipeline_status_unfenced_issue_99;

        EXECUTE $ddl$
            CREATE FUNCTION pipeline.update_pipeline_status(params json) RETURNS json
            LANGUAGE plpgsql
            AS $function$
            DECLARE
                v_pipeline_id uuid := NULLIF(params->>'pipeline_id', '')::uuid;
                v_group_id uuid := NULLIF(params->>'group_id', '')::uuid;
                v_group_execution_id uuid := NULLIF(params->>'group_execution_id', '')::uuid;
                v_pipeline_execution_id uuid := NULLIF(params->>'pipeline_execution_id', '')::uuid;
                v_status text := upper(NULLIF(btrim(params->>'status'), ''));
                v_current pipeline.pipeline_metadata_status%ROWTYPE;
            BEGIN
                SELECT * INTO v_current
                  FROM pipeline.pipeline_metadata_status
                 WHERE pmd_id = v_pipeline_id
                   AND (v_group_id IS NULL OR group_id = v_group_id)
                 ORDER BY updated_at DESC NULLS LAST
                 LIMIT 1
                 FOR UPDATE;

                IF NOT FOUND THEN
                    RETURN json_build_object('success', false,
                        'error', 'pipeline status row was not found');
                END IF;

                IF v_group_execution_id IS NOT NULL
                   AND v_current.group_execution_id IS DISTINCT FROM v_group_execution_id THEN
                    RETURN json_build_object(
                        'success', true, 'accepted', false, 'stale', true,
                        'reason', 'stale_group_execution',
                        'status', v_current.status,
                        'status_version', v_current.status_version,
                        'group_execution_id', v_current.group_execution_id,
                        'pipeline_execution_id', v_current.pipeline_execution_id);
                END IF;

                IF v_pipeline_execution_id IS NOT NULL
                   AND v_current.pipeline_execution_id IS NOT NULL
                   AND v_current.pipeline_execution_id IS DISTINCT FROM v_pipeline_execution_id THEN
                    RETURN json_build_object(
                        'success', true, 'accepted', false, 'stale', true,
                        'reason', 'stale_pipeline_execution',
                        'status', v_current.status,
                        'status_version', v_current.status_version,
                        'group_execution_id', v_current.group_execution_id,
                        'pipeline_execution_id', v_current.pipeline_execution_id);
                END IF;

                IF v_current.pipeline_execution_id IS NOT NULL
                   AND v_pipeline_execution_id IS NULL
                   AND v_status IN (
                       'RUNNING','HEARTBEAT','SUCCESS','SUCCESSFUL','COMPLETED',
                       'COMPLETED_WITH_ERRORS','ERROR','FAILED','TIMED_OUT','CANCELLED') THEN
                    RETURN json_build_object(
                        'success', true, 'accepted', false, 'stale', true,
                        'reason', 'missing_pipeline_execution',
                        'status', v_current.status,
                        'status_version', v_current.status_version,
                        'pipeline_execution_id', v_current.pipeline_execution_id);
                END IF;

                RETURN pipeline.update_pipeline_status_unfenced_issue_99(params);
            END;
            $function$;
        $ddl$;
    END IF;
END;
$migration$;

COMMIT;
