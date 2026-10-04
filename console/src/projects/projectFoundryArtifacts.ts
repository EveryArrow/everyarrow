export interface FoundryArtifactSummary {
  id: string;
  project_id: string;
  artifact_type: string;
  version_number: number;
  content_sha256: string | null;
  lifecycle_state: string;
  producer: string | null;
  provenance: Record<string, unknown> | string | null;
  metadata: Record<string, unknown> | null;
  storage_reference: string | null;
  embedded_content: boolean;
  content_size_bytes: number | null;
  created_at: string;
  updated_at: string;
}

export interface FoundryArtifactDetail extends Omit<
  FoundryArtifactSummary,
  'embedded_content' | 'content_size_bytes'
> {
  content: unknown | null;
}

export const foundryArtifactListParams = (
  projectId: string,
  customerId: string,
  surfaceId: string
): Record<string, unknown> => ({
  project_id: projectId,
  customer_id: customerId,
  surface_id: surfaceId,
});

export const foundryArtifactDetailParams = (
  projectId: string,
  customerId: string,
  artifactId: string,
  surfaceId: string
): Record<string, unknown> => ({
  project_id: projectId,
  customer_id: customerId,
  surface_id: surfaceId,
  artifact_id: artifactId,
});

export const sortFoundryArtifactsNewestFirst = (
  artifacts: FoundryArtifactSummary[]
): FoundryArtifactSummary[] =>
  [...artifacts].sort((left, right) => {
    const kindComparison = left.artifact_type.localeCompare(
      right.artifact_type
    );
    return kindComparison || right.version_number - left.version_number;
  });

export const foundryArtifactLabel = (
  artifact: Pick<FoundryArtifactSummary, 'artifact_type' | 'version_number'>
): string =>
  `${artifact.artifact_type.replace(/_/g, ' ')} v${artifact.version_number}`;
