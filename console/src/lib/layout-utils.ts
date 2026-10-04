import { DagNode } from '../types/pipeline';

/**
 * Gets the immediate connections (dependencies and dependents) for a node
 * @param nodes All nodes in the graph
 * @param nodeId ID of the node to get connections for
 * @returns Object containing the node's dependencies and dependents
 */
export function getNodeConnections(nodes: DagNode[], nodeId: string) {
  // Find direct dependencies (nodes that this node depends on)
  const node = nodes.find((n) => n.id === nodeId);
  const dependencies = node?.dependencies || [];

  // Find dependents (nodes that depend on this node)
  const dependents = nodes
    .filter((n) => n.dependencies?.includes(nodeId))
    .map((n) => n.id);

  return {
    dependencies,
    dependents,
  };
}

/**
 * Gets all nodes connected to the specified node (directly or indirectly)
 * @param nodes All nodes in the graph
 * @param nodeId ID of the node to start from
 * @param direction 'upstream' for dependencies, 'downstream' for dependents, 'both' for both
 * @param maxDepth Maximum depth to traverse (optional)
 * @returns Array of connected node IDs
 */
export function getConnectedNodes(
  nodes: DagNode[],
  nodeId: string,
  direction: 'upstream' | 'downstream' | 'both' = 'both',
  maxDepth: number = Number.POSITIVE_INFINITY
): string[] {
  const visited = new Set<string>();
  const result = new Set<string>();

  function traverse(currentId: string, depth = 0) {
    if (visited.has(currentId) || depth > maxDepth) return;
    visited.add(currentId);

    if (currentId !== nodeId) {
      result.add(currentId);
    }

    const { dependencies, dependents } = getNodeConnections(nodes, currentId);

    // Traverse upstream (dependencies)
    if (direction === 'upstream' || direction === 'both') {
      for (const depId of dependencies) {
        traverse(depId, depth + 1);
      }
    }

    // Traverse downstream (dependents)
    if (direction === 'downstream' || direction === 'both') {
      for (const depId of dependents) {
        traverse(depId, depth + 1);
      }
    }
  }

  traverse(nodeId);
  return Array.from(result);
}

/**
 * Identifies important nodes in the graph based on their connectivity
 * @param nodes All nodes in the graph
 * @param count Number of important nodes to identify
 * @returns Array of important node IDs
 */
export function getImportantNodes(nodes: DagNode[], count = 5): string[] {
  // Calculate node importance based on number of connections
  const nodeImportance = nodes.map((node) => {
    const { dependencies, dependents } = getNodeConnections(nodes, node.id);
    const connectionCount = dependencies.length + dependents.length;
    return {
      id: node.id,
      connectionCount,
    };
  });

  // Sort by connection count (descending)
  nodeImportance.sort((a, b) => b.connectionCount - a.connectionCount);

  // Return the top N nodes
  return nodeImportance.slice(0, count).map((n) => n.id);
}

/**
 * Creates a simplified graph by keeping only the most important nodes and their connections
 * @param nodes All nodes in the graph
 * @param maxNodes Maximum number of nodes to include in the simplified graph
 * @returns Simplified array of DagNodes
 */
export function createSimplifiedGraph(
  nodes: DagNode[],
  maxNodes = 20
): DagNode[] {
  if (nodes.length <= maxNodes) {
    return [...nodes];
  }

  // Get the most important nodes
  const importantNodeIds = getImportantNodes(nodes, maxNodes);

  // Create a new graph with only the important nodes
  return nodes
    .filter((node) => importantNodeIds.includes(node.id))
    .map((node) => {
      // Filter dependencies to only include those that are in the important nodes
      const filteredDependencies = node.dependencies?.filter((depId) =>
        importantNodeIds.includes(depId)
      );

      return {
        ...node,
        dependencies: filteredDependencies ?? [],
      };
    });
}

/**
 * Calculates a hierarchical layout for DAG nodes flowing from left to right
 * @param nodes The DAG nodes to layout
 * @param horizontalSpacing Horizontal spacing between levels (default: 300)
 * @param verticalSpacing Vertical spacing between nodes in the same level (default: 140)
 * @returns The same nodes with updated positions
 */
export function calculateHierarchicalLayout(
  nodes: DagNode[],
  horizontalSpacing = 300,
  verticalSpacing = 140
): DagNode[] {
  if (nodes.length === 0) return nodes;

  const nodeIds = new Set(nodes.map((node) => node.id));

  // Create a map of node IDs to their dependencies, ignoring dangling references.
  const dependencyMap = new Map<string, string[]>();
  nodes.forEach((node) => {
    dependencyMap.set(
      node.id,
      (node.dependencies || []).filter((dependencyId) => nodeIds.has(dependencyId))
    );
  });

  // Create a map of node IDs to the nodes that depend on them (reverse dependencies).
  const dependentMap = new Map<string, string[]>();
  nodes.forEach((node) => {
    const dependencies = dependencyMap.get(node.id) || [];
    dependencies.forEach((dependencyId) => {
      if (!dependentMap.has(dependencyId)) {
        dependentMap.set(dependencyId, []);
      }
      dependentMap.get(dependencyId)!.push(node.id);
    });
  });

  // Assign levels with an iterative topological pass first. This avoids recursive
  // stack blowups when orchestration metadata contains cycles or odd back-edges.
  const levels = new Map<string, number>();
  const inDegree = new Map<string, number>();

  nodes.forEach((node) => {
    inDegree.set(node.id, (dependencyMap.get(node.id) || []).length);
  });

  const queue: string[] = nodes
    .filter((node) => (inDegree.get(node.id) || 0) === 0)
    .map((node) => node.id);

  queue.forEach((nodeId) => levels.set(nodeId, 0));

  while (queue.length > 0) {
    const currentId = queue.shift()!;
    const currentLevel = levels.get(currentId) || 0;
    const dependents = dependentMap.get(currentId) || [];

    dependents.forEach((dependentId) => {
      levels.set(
        dependentId,
        Math.max(levels.get(dependentId) || 0, currentLevel + 1)
      );

      const nextInDegree = (inDegree.get(dependentId) || 0) - 1;
      inDegree.set(dependentId, nextInDegree);

      if (nextInDegree === 0) {
        queue.push(dependentId);
      }
    });
  }

  // Any remaining nodes belong to cyclic or otherwise unresolved components.
  // We still place them deterministically by anchoring them after any already
  // resolved dependencies, then walking the remaining component iteratively.
  const unresolved = new Set(
    nodes.map((node) => node.id).filter((nodeId) => !levels.has(nodeId))
  );

  while (unresolved.size > 0) {
    let progress = false;

    Array.from(unresolved).forEach((nodeId) => {
      const dependencies = dependencyMap.get(nodeId) || [];
      const resolvedLevels = dependencies
        .filter((dependencyId) => levels.has(dependencyId))
        .map((dependencyId) => levels.get(dependencyId)!);

      const hasUnresolvedDependency = dependencies.some((dependencyId) =>
        unresolved.has(dependencyId)
      );

      if (hasUnresolvedDependency && resolvedLevels.length === 0) {
        return;
      }

      levels.set(nodeId, resolvedLevels.length ? Math.max(...resolvedLevels) + 1 : 0);
      unresolved.delete(nodeId);
      progress = true;
    });

    if (!progress) {
      const [fallbackNodeId] = unresolved;
      if (!fallbackNodeId) {
        break;
      }

      const resolvedLevels = (dependencyMap.get(fallbackNodeId) || [])
        .filter((dependencyId) => levels.has(dependencyId))
        .map((dependencyId) => levels.get(dependencyId)!);

      levels.set(
        fallbackNodeId,
        resolvedLevels.length ? Math.max(...resolvedLevels) + 1 : 0
      );
      unresolved.delete(fallbackNodeId);
      console.warn(`Cycle detected while laying out pipeline graph near node ${fallbackNodeId}`);
    }
  }

  // Group nodes by level
  const nodesByLevel = new Map<number, string[]>();
  levels.forEach((level, nodeId) => {
    if (!nodesByLevel.has(level)) {
      nodesByLevel.set(level, []);
    }
    nodesByLevel.get(level)!.push(nodeId);
  });

  // Sort levels
  const sortedLevels = Array.from(nodesByLevel.keys()).sort((a, b) => a - b);

  // Calculate positions
  const positions = new Map<string, { x: number; y: number }>();

  // Position nodes in each level
  sortedLevels.forEach((level) => {
    const nodesInLevel = nodesByLevel.get(level)!;

    // Sort nodes within level to minimize edge crossings (simple heuristic)
    nodesInLevel.sort((a, b) => {
      const aDeps = dependencyMap.get(a) || [];
      const bDeps = dependencyMap.get(b) || [];
      return aDeps.length - bDeps.length;
    });

    // Calculate the total height needed for this level
    const levelHeight = nodesInLevel.length * verticalSpacing;
    // Calculate the starting Y position to center the nodes in this level
    const startY = -levelHeight / 2 + verticalSpacing / 2;

    // Position nodes vertically within their level
    nodesInLevel.forEach((nodeId, nodeIndex) => {
      // For left-to-right flow:
      // X coordinate is determined by the level (horizontal position)
      // Y coordinate is determined by the index within the level (vertical position)
      const x = level * horizontalSpacing;
      const y = startY + nodeIndex * verticalSpacing;
      positions.set(nodeId, { x, y });
    });
  });

  const firstLevel = sortedLevels[0];
  const firstLevelNodes = nodesByLevel.get(firstLevel) || [];
  firstLevelNodes.forEach((nodeId) => {
    if ((dependencyMap.get(nodeId) || []).length > 0) {
      console.error(`Node ${nodeId} in first level has incoming arrows.`);
    }
  });

  // Validate last level nodes (should have no outgoing arrows)
  const lastLevel = sortedLevels[sortedLevels.length - 1];
  const lastLevelNodes = nodesByLevel.get(lastLevel) || [];
  lastLevelNodes.forEach((nodeId) => {
    if ((dependentMap.get(nodeId) || []).length > 0) {
      console.error(`Node ${nodeId} in last level has outgoing arrows.`);
    }
  });

  // Update node positions
  return nodes.map((node) => {
    const position = positions.get(node.id);
    if (position) {
      return {
        ...node,
        position,
      };
    }
    return node;
  });
}
