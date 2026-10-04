-- Repair the existing transition owner; preserve deployed admission/fencing wrappers.
BEGIN;
DO $migration$
DECLARE
    owner_oid regprocedure;
    definition text;
    old_guard text := $old$           AND v_status = 'PENDING'
       ) THEN$old$;
    new_guard text := $new$           AND v_status = 'PENDING'
       )
       AND NOT (
           v_current.status = 'WAITING'
           AND v_current.pipeline_execution_id IS NULL
           AND v_status = 'QUEUED'
           AND v_pipeline_execution_id IS NOT NULL
           AND v_group_execution_id IS NOT DISTINCT FROM v_current.group_execution_id
           AND NULLIF(params->>'group_execution_id', '') IS NOT NULL
           AND NULLIF(v_instance_id, '') IS NOT NULL
           AND COALESCE(v_instance_provider IN ('DOCKER', 'EC2'), false)
       ) THEN$new$;
BEGIN
    owner_oid := COALESCE(
        to_regprocedure('pipeline.update_pipeline_status_unfenced_issue_99(json)'),
        to_regprocedure('pipeline.update_pipeline_status_before_claim_issue_99(json)'),
        to_regprocedure('pipeline.update_pipeline_status(json)'));
    definition := replace(pg_get_functiondef(owner_oid), E'\r\n', E'\n');
    IF position(new_guard IN definition) > 0 THEN
        RETURN;
    END IF;
    IF definition IS NULL OR position(old_guard IN definition) = 0
       OR position('status_regression' IN definition) = 0 THEN
        RAISE EXCEPTION 'Unexpected status transition owner; reservation repair not applied';
    END IF;
    EXECUTE replace(definition, old_guard, new_guard);
END;
$migration$;
COMMIT;
