const EXECUTION_SEARCH_PARAMS = [
  'group_execution_id',
  'metadata_id',
  'execution_id',
  'pipeline_metadata_id',
  'pipeline_execution_id',
];

export const selectOrchestration = (
  searchParams: URLSearchParams,
  orchestrationId?: string
) => {
  const nextSearchParams = new URLSearchParams(searchParams);

  if (orchestrationId) {
    nextSearchParams.set('orchestration_id', orchestrationId);
  } else {
    nextSearchParams.delete('orchestration_id');
  }

  EXECUTION_SEARCH_PARAMS.forEach((param) => nextSearchParams.delete(param));
  return nextSearchParams;
};
