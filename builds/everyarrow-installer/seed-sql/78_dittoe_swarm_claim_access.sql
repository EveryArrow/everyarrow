-- Restore the established runtime entrypoint policy after the claim wrapper
-- replaced a renamed function. Do not broaden table access or bypass fencing.
BEGIN;
ALTER FUNCTION pipeline.update_pipeline_status(json) SECURITY DEFINER;
ALTER FUNCTION pipeline.update_pipeline_status(json) SET search_path TO pipeline, public;
REVOKE ALL ON FUNCTION pipeline.update_pipeline_status(json) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION pipeline.update_pipeline_status(json) TO ea_runtime;
COMMIT;
