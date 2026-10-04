-- Canonical attempt admission: no new execution store or table.
BEGIN;
DO $migration$
BEGIN
    IF to_regprocedure('pipeline.update_pipeline_status_before_claim_issue_99(json)') IS NULL THEN
        ALTER FUNCTION pipeline.update_pipeline_status(json) RENAME TO update_pipeline_status_before_claim_issue_99;
    END IF;
END;
$migration$;

CREATE OR REPLACE FUNCTION pipeline.update_pipeline_status(params json) RETURNS json
LANGUAGE plpgsql AS $function$
DECLARE
    v_current pipeline.pipeline_metadata_status%ROWTYPE;
    v_request jsonb;
BEGIN
    IF COALESCE((params->>'claim_only')::boolean, false) = false THEN
        RETURN pipeline.update_pipeline_status_before_claim_issue_99(params);
    END IF;
    -- Missing identity or tenant scope never grants execution.
    IF NULLIF(params->>'customer_id', '') IS NULL
       OR NULLIF(params->>'project_id', '') IS NULL
       OR NULLIF(params->>'group_execution_id', '') IS NULL
       OR NULLIF(params->>'pipeline_execution_id', '') IS NULL
       OR NULLIF(params->>'instance_id', '') IS NULL
       OR params->>'instance_provider' NOT IN ('DOCKER', 'EC2')
       OR NULLIF(params->>'instance_provider', '') IS NULL THEN
        RETURN json_build_object('success', false, 'accepted', false, 'reason', 'missing_claim_identity');
    END IF;
    SELECT s.* INTO v_current
      FROM pipeline.pipeline_metadata_status s
      JOIN pipeline.pipeline_metadata_group g ON g.id = s.group_id
     WHERE s.pmd_id = (params->>'pipeline_id')::uuid
       AND s.group_id = (params->>'group_id')::uuid
       AND g.customer_id = (params->>'customer_id')::uuid
       AND g.project_id = (params->>'project_id')::uuid
     FOR UPDATE OF s;
    IF NOT FOUND THEN
        RETURN json_build_object('success', true, 'accepted', false, 'reason', 'claim_not_available');
    END IF;
    IF v_current.status IS DISTINCT FROM 'QUEUED'
       OR v_current.group_execution_id IS DISTINCT FROM (params->>'group_execution_id')::uuid
       OR v_current.pipeline_execution_id IS DISTINCT FROM (params->>'pipeline_execution_id')::uuid
       OR v_current.instance_id IS DISTINCT FROM params->>'instance_id'
       OR v_current.instance_provider IS DISTINCT FROM params->>'instance_provider' THEN
        RETURN json_build_object('success', true, 'accepted', false, 'reason', 'claim_not_available');
    END IF;
    -- This row lock is held through the existing status transition, so only one
    -- pool consumer gets an affirmative response. An ambiguous response is not replayable.
    v_request := jsonb_build_object(
        'pipeline_id', params->>'pipeline_id', 'group_id', params->>'group_id',
        'group_execution_id', params->>'group_execution_id',
        'pipeline_execution_id', params->>'pipeline_execution_id',
        'instance_id', params->>'instance_id', 'instance_provider', params->>'instance_provider',
        'status', 'RUNNING');
    RETURN pipeline.update_pipeline_status_before_claim_issue_99(v_request::json);
END;
$function$;
COMMIT;
