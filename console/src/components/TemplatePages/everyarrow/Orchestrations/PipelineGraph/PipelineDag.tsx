import type React from 'react';

import { useCallback, useMemo, useState, useEffect } from 'react';
import ReactFlow, {
  Background,
  Controls,
  MiniMap,
  useNodesState,
  useEdgesState,
  type Node,
  type Edge,
  MarkerType,
  Panel,
  useReactFlow,
} from 'reactflow';
import 'reactflow/dist/style.css';
import { Loader2 } from 'lucide-react';
import { DagNode } from '../../../../../types/pipeline';
import { CustomNode } from './CustomNode';
import {
  calculateHierarchicalLayout,
  getConnectedNodes,
} from '../../../../../lib/layout-utils';
import { FocusControls } from './FocusControls';
import {
  countExecutionStatuses,
  normalizeExecutionStatus,
} from '../../../../../utils/executionStatus';

interface PipelineDagProps {
  nodes: DagNode[];
  isLoading: boolean;
  selectedExecutionId: string | undefined;
  onNodeClick?: (nodeId: string, metadata: DagNode['data']) => void;
  onBackgroundClick?: () => void;
}

// Register custom node types
const nodeTypes = {
  customNode: CustomNode,
};

export function PipelineDag({
  nodes,
  isLoading,
  selectedExecutionId,
  onNodeClick,
  onBackgroundClick,
}: PipelineDagProps) {
  const [searchTerm, setSearchTerm] = useState('');
  const [focusedNodeId, setFocusedNodeId] = useState<string | null>(null);
  const reactFlowInstance = useReactFlow();
  const statusCounts = useMemo(
    () => countExecutionStatuses(nodes.map((node) => node.data.status ?? null)),
    [nodes]
  );

  const filteredNodes = useMemo(() => {
    let result = [...nodes];

    if (searchTerm) {
      result = result.filter((node) =>
        node.data.label?.toLowerCase().includes(searchTerm.toLowerCase())
      );
    }

    if (focusedNodeId) {
      return result;
    }
    return result;
  }, [nodes, searchTerm, focusedNodeId]);

  const highlightedNodes = useMemo(() => {
    if (!focusedNodeId) {
      return new Set<string>();
    }

    const connectedNodeIds = getConnectedNodes(
      filteredNodes,
      focusedNodeId,
      'both',
      1
    );
    connectedNodeIds.push(focusedNodeId);
    return new Set(connectedNodeIds);
  }, [filteredNodes, focusedNodeId]);

  const layoutedStructure = useMemo(() => {
    if (filteredNodes.length === 0) {
      return [];
    }

    return calculateHierarchicalLayout(
      filteredNodes.map((node) => ({
        ...node,
        data: {} as DagNode['data'],
      }))
    );
  }, [
    filteredNodes
      .map((node) =>
        JSON.stringify({
          id: node.id,
          dependencies: node.dependencies || [],
        })
      )
      .join('|'),
  ]);

  const layoutedNodes = useMemo(() => {
    const positions = new Map(
      layoutedStructure.map((node) => [
        node.id,
        node.position || { x: 0, y: 0 },
      ])
    );

    return filteredNodes.map((node) => ({
      ...node,
      position: positions.get(node.id) || node.position || { x: 0, y: 0 },
    }));
  }, [filteredNodes, layoutedStructure]);

  const initialNodes: Node[] = useMemo(() => {
    return layoutedNodes.map((node) => ({
      id: node.id,
      type: 'customNode',
      position: node.position || { x: 0, y: 0 },
      data: {
        ...node.data,
        isFocused: node.id === focusedNodeId,
        isHighlighted: focusedNodeId ? highlightedNodes.has(node.id) : true,
        inExecutionView: node.data.status !== undefined,
        onFocus: () => {
          setFocusedNodeId(node.id);
          if (onNodeClick) {
            onNodeClick(node.id, node.data);
          }
        },
      },
    }));
  }, [layoutedNodes, focusedNodeId, highlightedNodes, onNodeClick]);

  const initialEdges: Edge[] = useMemo(() => {
    const edges: Edge[] = [];

    layoutedNodes.forEach((node) => {
      if (node.dependencies && node.dependencies.length > 0) {
        node.dependencies.forEach((dependsOnId) => {
          const dependencyExists = layoutedNodes.some(
            (n) => n.id === dependsOnId
          );

          if (dependencyExists) {
            const isHighlighted =
              !focusedNodeId ||
              (highlightedNodes.has(node.id) &&
                highlightedNodes.has(dependsOnId));

            edges.push({
              id: `${dependsOnId}-${node.id}`,
              source: dependsOnId,
              target: node.id,
              animated: isHighlighted,
              style: {
                stroke: isHighlighted ? '#f97316' : '#cbd5e1',
                strokeWidth: isHighlighted ? 2 : 1,
                opacity: isHighlighted ? 1 : 0.5,
              },
              markerEnd: {
                type: MarkerType.ArrowClosed,
                width: 20,
                height: 20,
                color: isHighlighted ? '#f97316' : '#cbd5e1',
              },
              hidden: false,
            });
          }
        });
      }
    });
    return edges;
  }, [layoutedNodes, focusedNodeId, highlightedNodes]);

  const [reactFlowNodes, setNodes, onNodesChange] = useNodesState(initialNodes);
  const [reactFlowEdges, setEdges, onEdgesChange] = useEdgesState(initialEdges);

  useEffect(() => {
    setNodes(initialNodes);
    setEdges(initialEdges);
  }, [initialNodes, initialEdges, setNodes, setEdges]);

  const onNodeClickInternal = useCallback(
    (_event: React.MouseEvent, node: Node) => {
      setFocusedNodeId(node.id);

      if (onNodeClick) {
        onNodeClick(node.id, node.data);
      }
    },
    [onNodeClick]
  );

  const handleSearch = useCallback((term: string) => {
    setSearchTerm(term);
  }, []);

  const handleFocusNode = useCallback((nodeId: string | null) => {
    setFocusedNodeId(nodeId);
  }, []);

  const handleZoomIn = useCallback(() => {
    reactFlowInstance.zoomIn();
  }, [reactFlowInstance]);

  const handleZoomOut = useCallback(() => {
    reactFlowInstance.zoomOut();
  }, [reactFlowInstance]);

  const handleFitView = useCallback(() => {
    reactFlowInstance.fitView();
  }, [reactFlowInstance]);

  if (isLoading) {
    return (
      <div className="flex items-center justify-center h-[600px] text-slate-900">
        <Loader2 className="h-8 w-8 animate-spin text-orange-500" />
        <span className="ml-2 text-lg">Loading pipeline data...</span>
      </div>
    );
  }

  if (nodes.length === 0 && !isLoading) {
    return (
      <div className="flex items-center justify-center h-[600px] text-slate-500">
        {selectedExecutionId
          ? 'No pipeline data available for this execution'
          : 'Select an orchestration to view the DAG'}
      </div>
    );
  }

  return (
    <div className="h-[600px] w-full bg-white">
      <ReactFlow
        style={{ backgroundColor: '#ffffff' }}
        nodes={reactFlowNodes}
        edges={reactFlowEdges}
        onNodesChange={onNodesChange}
        onEdgesChange={onEdgesChange}
        onNodeClick={onNodeClickInternal}
        onPaneClick={() => {
          setFocusedNodeId(null);
          if (onBackgroundClick) {
            onBackgroundClick();
          }
        }}
        nodeTypes={nodeTypes}
        fitView
        attributionPosition="bottom-right"
        nodesDraggable={false}
        nodesConnectable={false}
        elementsSelectable={true}
        connectOnClick={false}
        minZoom={0.1}
        maxZoom={2}
        defaultEdgeOptions={{
          animated: true,
          style: {
            stroke: '#f97316',
            strokeWidth: 2,
          },
          markerEnd: {
            type: MarkerType.ArrowClosed,
            width: 20,
            height: 20,
            color: '#f97316',
          },
        }}
      >
        <Background color="#f1f5f9" gap={16} />
        <Controls className="bg-white text-slate-900 border-slate-200" />
        <MiniMap
          nodeStrokeColor={(n) => {
            const status = normalizeExecutionStatus(n.data?.status);
            if (['PENDING', 'QUEUED', 'PROVISIONING'].includes(status))
              return '#94a3b8';
            if (['FAILED', 'TIMED_OUT', 'CANCELLED'].includes(status))
              return '#ef4444';
            if (status === 'SUCCESSFUL') return '#22c55e';
            if (status === 'COMPLETED_WITH_ERRORS') return '#f59e0b';
            if (status === 'RUNNING') return '#2563eb';
            return '#94a3b8';
          }}
          nodeColor={(n) => {
            const status = normalizeExecutionStatus(n.data?.status);
            if (['PENDING', 'QUEUED', 'PROVISIONING'].includes(status))
              return '#f8fafc';
            if (['FAILED', 'TIMED_OUT', 'CANCELLED'].includes(status))
              return '#fee2e2';
            if (status === 'SUCCESSFUL') return '#dcfce7';
            if (status === 'COMPLETED_WITH_ERRORS') return '#fef3c7';
            if (status === 'RUNNING') return '#dbeafe';
            return '#ffffff';
          }}
          maskColor="rgba(241, 245, 249, 0.5)"
        />
        <Panel position="top-right" className="z-10">
          <FocusControls
            nodeCount={nodes.length}
            edgeCount={initialEdges.length}
            onSearch={handleSearch}
            onFocusNode={handleFocusNode}
            onZoomIn={handleZoomIn}
            onZoomOut={handleZoomOut}
            onFitView={handleFitView}
            focusedNodeId={focusedNodeId}
            statusCounts={statusCounts}
          />
        </Panel>
      </ReactFlow>
    </div>
  );
}
