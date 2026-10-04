import type { DagNode, DagNodeData } from '../types/pipeline';
import { PipelineMetadataDependency } from '../models/everyarrow/PipelineMetadataDependency';

/**
 * Converts a workflow DAG node to a pipeline viewer DAG node
 */
export function convertWorkflowDagToPipelineViewerDag(
  workflowNodes: DagNode[]
): DagNode[] {
  return workflowNodes.map((node) => {
    // Create node data that matches the pipeline viewer format
    const nodeData: DagNodeData = {
      id: node.id,
      label: node.data.label,
      ...(node.data.status !== undefined && { status: node.data.status }),
      ...(node.data.duration !== undefined && { duration: node.data.duration }),
      ...(node.data.metadata_id && { metadata_id: node.data.metadata_id }),
      ...(node.data.execution_id && { execution_id: node.data.execution_id }),
      ...(node.data.group_execution_id && {
        group_execution_id: node.data.group_execution_id,
      }),
    };

    // Return the converted node
    return {
      id: node.id,
      data: { ...nodeData },
      dependencies: node.dependencies || [],
    };
  });
}

/**
 * Checks if adding a new dependency would create a cycle in the DAG
 * @param dependencies Current dependencies
 * @param sourceId ID of the source node (where the edge starts)
 * @param targetId ID of the target node (where the edge ends)
 * @returns boolean - true if a cycle would be created
 */
export function wouldCreateCycle(
  dependencies: PipelineMetadataDependency[],
  sourceId: string,
  targetId: string
): boolean {
  // Create a dependency map for faster lookups
  const dependencyMap = new Map<string, string[]>();

  dependencies.forEach((dep) => {
    const { pipelineMetadataId, dependentPipelineMetadataId } = dep;
    if (!dependencyMap.has(pipelineMetadataId)) {
      dependencyMap.set(pipelineMetadataId, []);
    }
    dependencyMap.get(pipelineMetadataId)!.push(dependentPipelineMetadataId);
  });

  // Add the proposed dependency
  if (!dependencyMap.has(targetId)) {
    dependencyMap.set(targetId, []);
  }
  dependencyMap.get(targetId)!.push(sourceId);

  // Check for cycles using DFS
  const visited = new Set<string>();
  const stack = new Set<string>();

  function hasCycle(nodeId: string): boolean {
    if (stack.has(nodeId)) {
      return true; // Found a cycle
    }

    if (visited.has(nodeId)) {
      return false; // Already checked, no cycle
    }

    visited.add(nodeId);
    stack.add(nodeId);

    const dependencies = dependencyMap.get(nodeId) || [];
    for (const depId of dependencies) {
      if (hasCycle(depId)) {
        return true;
      }
    }

    stack.delete(nodeId);
    return false;
  }

  // Start DFS from the target node
  return hasCycle(targetId);
}
