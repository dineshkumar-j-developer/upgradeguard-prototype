<<<<<<< HEAD
import { useEffect, useMemo, useState } from 'react';
=======
import { memo, useCallback, useEffect, useMemo, useRef, useState } from 'react';
>>>>>>> 7e313332eec4c1662468507dbd871627f2fd948f
import {
  Background,
  Controls,
  Handle,
  MiniMap,
  Position,
  ReactFlow,
  type Edge,
  type Node,
  type NodeProps,
  type ReactFlowInstance,
} from '@xyflow/react';
<<<<<<< HEAD
import { Table, Network, AlertTriangle, X } from 'lucide-react';
import type { DependencyNodeInfo, ModuleDependencyGraph } from '../../types/api';
import { buildFlowGraph, type GraphNodeData, type NodeChangeStatus } from './graphLayout';
=======
import {
  AlertTriangle,
  Crosshair,
  Maximize,
  Maximize2,
  Minimize2,
  Network,
  RotateCcw,
  Search,
  Table,
  X,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import type { ModuleDependencyGraph } from '../../types/api';
import {
  buildFlowGraph,
  type GraphNodeData,
  type NodeChangeStatus,
} from './graphLayout';
>>>>>>> 7e313332eec4c1662468507dbd871627f2fd948f
import { cn } from '../../utils/cn';
import { Badge } from '../ui/Badge';
import { EmptyState } from '../ui/Feedback';
import { Pagination } from '../ui/Pagination';
import { InfoTip } from '../ui/Tooltip';
import { ResolutionStatusBadge } from '../status/StatusBadge';

const statusStyles: Record<NodeChangeStatus, string> = {
  root: 'border-indigo-600 bg-indigo-50/95 ring-1 ring-indigo-200 dark:border-indigo-400 dark:bg-indigo-950/80 dark:ring-indigo-800',
  added: 'border-emerald-500 bg-emerald-50/95 dark:border-emerald-400 dark:bg-emerald-950/70',
  removed: 'border-rose-500 bg-rose-50/95 dark:border-rose-400 dark:bg-rose-950/70',
  modified: 'border-sky-500 bg-sky-50/95 dark:border-sky-400 dark:bg-sky-950/70',
  conflict: 'border-amber-500 bg-amber-50/95 dark:border-amber-400 dark:bg-amber-950/70',
  unresolved: 'border-rose-600 border-dashed bg-rose-50/95 dark:border-rose-500 dark:bg-rose-950/70',
  direct: 'border-slate-400 border-l-4 border-l-indigo-500 bg-white dark:border-slate-500 dark:border-l-indigo-400 dark:bg-slate-900',
  transitive: 'border-slate-300 border-dashed bg-slate-50/95 dark:border-slate-700 dark:bg-slate-900/75',
};

const statusLabelMap: Record<NodeChangeStatus, string> = {
  root: 'Root',
  added: 'Added',
  removed: 'Removed',
  modified: 'Modified',
  conflict: 'Conflict',
  unresolved: 'Unresolved',
  direct: 'Direct',
  transitive: 'Transitive',
};

interface InteractiveNodeData extends GraphNodeData {
  isHighlighted?: boolean;
  isSelected?: boolean;
  isDimmed?: boolean;
  isSearchMatch?: boolean;
}

const DependencyNodeCard = memo(function DependencyNodeCard({ data }: NodeProps) {
  const nodeData = data as InteractiveNodeData;
  const [hovered, setHovered] = useState(false);

  return (
    <div
      onMouseEnter={() => setHovered(true)}
      onMouseLeave={() => setHovered(false)}
      title={`${nodeData.fullCoordinate} | scope: ${nodeData.scope} | depth: ${nodeData.depth}`}
      className={cn(
        'relative w-[252px] rounded-xl border-2 px-3.5 py-2.5 text-left shadow-sm transition-opacity duration-150',
        statusStyles[nodeData.status],
        nodeData.isSelected && 'ring-2 ring-indigo-500 ring-offset-2 dark:ring-offset-slate-950',
        nodeData.isSearchMatch && !nodeData.isSelected && 'ring-2 ring-amber-400 ring-offset-1',
        nodeData.isDimmed && 'opacity-30',
      )}
    >
      <Handle type="target" position={Position.Left} className="!h-2.5 !w-2.5 !bg-slate-400" />

      <div className="flex items-start justify-between gap-2">
        <p className="truncate text-xs font-semibold text-slate-900 dark:text-slate-100">
          {nodeData.label}
        </p>
        <span className="shrink-0 rounded bg-slate-200/80 px-1.5 py-0.5 text-[10px] font-medium text-slate-700 dark:bg-slate-800 dark:text-slate-300">
          {statusLabelMap[nodeData.status]}
        </span>
      </div>

      <p className="mt-0.5 truncate font-mono text-[10px] text-slate-500 dark:text-slate-400">
        {nodeData.groupId}
      </p>

      <div className="mt-2 flex items-center justify-between gap-2">
        <span className="truncate font-mono text-[11px] font-medium text-slate-800 dark:text-slate-200">
          {nodeData.version ?? 'unversioned'}
        </span>
        <div className="flex items-center gap-1">
          <span className="rounded bg-slate-200/70 px-1.5 py-0.5 text-[10px] text-slate-700 dark:bg-slate-800 dark:text-slate-300">
            {nodeData.scope}
          </span>
          <span className="rounded bg-slate-100 px-1.5 py-0.5 font-mono text-[10px] text-slate-500 dark:bg-slate-800/70 dark:text-slate-400">
            d{nodeData.depth}
          </span>
        </div>
      </div>

      <Handle type="source" position={Position.Right} className="!h-2.5 !w-2.5 !bg-slate-400" />

      {hovered && (
        <div
          role="tooltip"
          className="pointer-events-none absolute left-1/2 bottom-full z-50 mb-2 w-72 -translate-x-1/2 rounded-lg border border-slate-200 bg-slate-900 p-3 text-[11px] text-slate-100 shadow-xl dark:border-slate-700"
        >
          <p className="break-all font-mono font-semibold text-white">
            {nodeData.fullCoordinate}
          </p>
          <dl className="mt-1.5 grid grid-cols-2 gap-x-2 gap-y-1 text-[10px] text-slate-300">
            <dt className="text-slate-400">Relation:</dt>
            <dd>{nodeData.direct ? 'Direct' : 'Transitive'}</dd>
            <dt className="text-slate-400">Scope:</dt>
            <dd>{nodeData.scope}</dd>
            <dt className="text-slate-400">Depth:</dt>
            <dd>{nodeData.depth}</dd>
            <dt className="text-slate-400">Managed:</dt>
            <dd>
              {nodeData.managedVersion ? 'Version ' : ''}
              {nodeData.managedScope ? 'Scope' : ''}
              {!nodeData.managedVersion && !nodeData.managedScope ? 'No' : ''}
            </dd>
            <dt className="text-slate-400">Optional:</dt>
            <dd>{nodeData.optional ? 'Yes' : 'No'}</dd>
            <dt className="text-slate-400">Resolved:</dt>
            <dd>{nodeData.resolved ? 'Yes' : 'No'}</dd>
          </dl>
          {nodeData.resolutionError && (
            <p className="mt-1.5 break-words text-[10px] text-rose-300">
              Error: {nodeData.resolutionError}
            </p>
          )}
        </div>
      )}
    </div>
  );
});

const nodeTypes = {
  dependencyNode: DependencyNodeCard,
};

export interface DependencyGraphViewProps {
  graph: ModuleDependencyGraph;
  title?: string;
  addedKeys?: Set<string>;
  removedKeys?: Set<string>;
  modifiedKeys?: Set<string>;
  conflictKeys?: Set<string>;
  heightClass?: string;
  defaultView?: 'graph' | 'table';
}

export function DependencyGraphView({
  graph,
  title,
  addedKeys,
  removedKeys,
  modifiedKeys,
  conflictKeys,
  heightClass = 'h-[500px]',
  defaultView = 'graph',
}: DependencyGraphViewProps) {
  const containerRef = useRef<HTMLDivElement>(null);
  const canvasWrapperRef = useRef<HTMLDivElement>(null);
  const [rfInstance, setRfInstance] = useState<ReactFlowInstance | null>(null);

  const [view, setView] = useState<'graph' | 'table'>(defaultView);
  const [tableFilter, setTableFilter] = useState('');
<<<<<<< HEAD
  const [page, setPage] = useState(1);
  const [selectedNodeId, setSelectedNodeId] = useState<string | null>(null);
  const PAGE_SIZE = 25;

  useEffect(() => {
    setPage(1);
  }, [tableFilter, graph.sourceFile]);

  const selectedNode: DependencyNodeInfo | undefined = useMemo(
    () => (selectedNodeId ? graph.nodes.find((n) => n.nodeId === selectedNodeId) : undefined),
    [graph.nodes, selectedNodeId],
  );
=======
  const [graphSearch, setGraphSearch] = useState('');
  const [selectedNodeId, setSelectedNodeId] = useState<string | null>(null);
  const [isFullscreen, setIsFullscreen] = useState(false);
>>>>>>> 7e313332eec4c1662468507dbd871627f2fd948f

  const layout = useMemo(
    () => buildFlowGraph(graph, { addedKeys, removedKeys, modifiedKeys, conflictKeys }),
    [graph, addedKeys, removedKeys, modifiedKeys, conflictKeys],
  );

  // Reset selection if graph changes
  useEffect(() => {
    setSelectedNodeId(null);
  }, [graph]);

  // Sync native browser fullscreenchange events (including Escape key in native mode)
  useEffect(() => {
    const handleFullscreenChange = () => {
      const active = document.fullscreenElement === containerRef.current;
      setIsFullscreen(active);
    };
    document.addEventListener('fullscreenchange', handleFullscreenChange);
    return () => document.removeEventListener('fullscreenchange', handleFullscreenChange);
  }, []);

  // Support Escape key in CSS-fallback fullscreen mode
  useEffect(() => {
    if (!isFullscreen) return;
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        if (document.fullscreenElement) {
          document.exitFullscreen().catch(() => {});
        }
        setIsFullscreen(false);
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isFullscreen]);

  // Fit graph when entering/exiting fullscreen or when canvas container resizes
  useEffect(() => {
    if (!rfInstance || view !== 'graph') return;
    const timer = window.setTimeout(() => {
      rfInstance.fitView({ padding: 0.18, duration: 200 });
    }, 60);
    return () => window.clearTimeout(timer);
  }, [isFullscreen, rfInstance, view]);

  useEffect(() => {
    const el = canvasWrapperRef.current;
    if (!el || !rfInstance || typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(() => {
      rfInstance.fitView({ padding: 0.18 });
    });
    observer.observe(el);
    return () => observer.disconnect();
  }, [rfInstance, view]);

  const toggleFullscreen = useCallback(async () => {
    if (!isFullscreen) {
      setIsFullscreen(true);
      try {
        if (containerRef.current?.requestFullscreen) {
          await containerRef.current.requestFullscreen();
        }
      } catch {
        // Headless/restricted environments fall back cleanly to fixed-inset CSS fullscreen
      }
    } else {
      setIsFullscreen(false);
      try {
        if (document.fullscreenElement && document.exitFullscreen) {
          await document.exitFullscreen();
        }
      } catch {
        // Ignore
      }
    }
  }, [isFullscreen]);

  // Search matching nodes
  const searchMatchedIds = useMemo(() => {
    const q = graphSearch.trim().toLowerCase();
    if (!q) return new Set<string>();
    const ids = new Set<string>();
    for (const node of layout.nodes) {
      const d = node.data;
      if (
        d.coordinate.toLowerCase().includes(q) ||
        (d.version ?? '').toLowerCase().includes(q) ||
        d.scope.toLowerCase().includes(q)
      ) {
        ids.add(node.id);
      }
    }
    return ids;
  }, [graphSearch, layout.nodes]);

  // Connected nodes & edges for selected node highlighting
  const selectionContext = useMemo(() => {
    if (!selectedNodeId) return null;
    const connectedNodeIds = new Set<string>([selectedNodeId]);
    const connectedEdgeIds = new Set<string>();
    const incomingNames: string[] = [];
    const outgoingNames: string[] = [];

    for (const edge of layout.edges) {
      if (edge.source === selectedNodeId) {
        connectedNodeIds.add(edge.target);
        connectedEdgeIds.add(edge.id);
        outgoingNames.push(edge.target);
      } else if (edge.target === selectedNodeId) {
        connectedNodeIds.add(edge.source);
        connectedEdgeIds.add(edge.id);
        incomingNames.push(edge.source);
      }
    }

    const selectedNode = layout.nodes.find((n) => n.id === selectedNodeId) ?? null;
    return {
      selectedNode,
      connectedNodeIds,
      connectedEdgeIds,
      incomingCount: incomingNames.length,
      outgoingCount: outgoingNames.length,
    };
  }, [selectedNodeId, layout.nodes, layout.edges]);

  const displayNodes = useMemo<Node<InteractiveNodeData>[]>(() => {
    const hasSearch = graphSearch.trim().length > 0;
    return layout.nodes.map((node) => {
      const isSelected = selectedNodeId === node.id;
      const isSearchMatch = hasSearch && searchMatchedIds.has(node.id);
      let isDimmed = false;
      if (selectionContext) {
        isDimmed = !selectionContext.connectedNodeIds.has(node.id);
      } else if (hasSearch) {
        isDimmed = !isSearchMatch;
      }

      return {
        ...node,
        selected: isSelected,
        data: {
          ...node.data,
          isSelected,
          isSearchMatch,
          isHighlighted: selectionContext ? selectionContext.connectedNodeIds.has(node.id) : false,
          isDimmed,
        },
      };
    });
  }, [layout.nodes, selectedNodeId, selectionContext, graphSearch, searchMatchedIds]);

  const displayEdges = useMemo<Edge[]>(() => {
    if (!selectionContext) return layout.edges;
    return layout.edges.map((edge) => {
      const isConnected = selectionContext.connectedEdgeIds.has(edge.id);
      return {
        ...edge,
        animated: isConnected,
        style: {
          ...edge.style,
          strokeWidth: isConnected ? 2.75 : 1,
          opacity: isConnected ? 1 : 0.18,
        },
      };
    });
  }, [layout.edges, selectionContext]);

  const focusFirstSearchMatch = useCallback(() => {
    if (!rfInstance || searchMatchedIds.size === 0) return;
    const firstId = [...searchMatchedIds][0];
    const targetNode = layout.nodes.find((n) => n.id === firstId);
    if (!targetNode) return;
    setSelectedNodeId(firstId);
    rfInstance.setCenter(targetNode.position.x + 126, targetNode.position.y + 48, {
      zoom: 1.05,
      duration: 250,
    });
  }, [rfInstance, searchMatchedIds, layout.nodes]);

  const handleZoomIn = useCallback(() => rfInstance?.zoomIn({ duration: 150 }), [rfInstance]);
  const handleZoomOut = useCallback(() => rfInstance?.zoomOut({ duration: 150 }), [rfInstance]);
  const handleFitScreen = useCallback(
    () => rfInstance?.fitView({ padding: 0.18, duration: 200 }),
    [rfInstance],
  );
  const handleCenterGraph = useCallback(() => {
    if (!rfInstance) return;
    const rootNode = layout.nodes.find((n) => n.id === graph.rootNodeId) ?? layout.nodes[0];
    if (rootNode) {
      rfInstance.setCenter(rootNode.position.x + 126, rootNode.position.y + 48, {
        zoom: 0.9,
        duration: 250,
      });
    } else {
      rfInstance.fitView({ padding: 0.2, duration: 200 });
    }
  }, [rfInstance, layout.nodes, graph.rootNodeId]);

  const handleResetView = useCallback(() => {
    setSelectedNodeId(null);
    setGraphSearch('');
    rfInstance?.fitView({ padding: 0.18, duration: 200 });
  }, [rfInstance]);

  const filteredTableNodes = useMemo(() => {
    const q = tableFilter.trim().toLowerCase();
    if (!q) return graph.nodes;
    return graph.nodes.filter(
      (n) =>
        n.groupId.toLowerCase().includes(q) ||
        n.artifactId.toLowerCase().includes(q) ||
        (n.version ?? '').toLowerCase().includes(q) ||
        n.scope.toLowerCase().includes(q),
    );
  }, [graph.nodes, tableFilter]);

  const paginatedNodes = useMemo(
    () => filteredNodes.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE),
    [filteredNodes, page],
  );

  if (graph.nodes.length === 0) {
    return (
      <EmptyState
        icon={<Network className="h-6 w-6" />}
        title="No dependency nodes in this module graph"
        description={
          graph.status === 'FAILED'
            ? 'Resolution failed for this module. Check diagnostics for details.'
            : 'The backend returned zero resolved dependency nodes for this module.'
        }
      />
    );
  }

  return (
    <div
      ref={containerRef}
      data-fullscreen={isFullscreen ? 'true' : 'false'}
      className={cn(
        'space-y-3',
        isFullscreen &&
          'fixed inset-0 z-50 flex flex-col bg-white p-4 sm:p-6 dark:bg-slate-950',
      )}
    >
      {/* Header & Graph/Table toggle */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2">
          {title && <h4 className="text-sm font-semibold text-slate-900 dark:text-slate-100">{title}</h4>}
          <span className="font-mono text-xs text-slate-500 dark:text-slate-400">{graph.sourceFile}</span>
          <ResolutionStatusBadge status={graph.status} />
          <Badge variant="neutral">{graph.nodes.length} nodes</Badge>
          <Badge variant="neutral">{graph.edges.length} edges</Badge>
          {graph.conflicts.length > 0 && (
            <Badge variant="warning" className="gap-1">
              <span>{graph.conflicts.length} conflicts</span>
              <InfoTip
                label="Dependency Conflict"
                content="Maven mediated between multiple requested versions of the same artifact."
              />
            </Badge>
          )}
          {graph.unresolvedArtifacts.length > 0 && (
            <Badge variant="danger">{graph.unresolvedArtifacts.length} unresolved</Badge>
          )}
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <div className="inline-flex rounded-lg border border-slate-200 bg-slate-100 p-0.5 dark:border-slate-700 dark:bg-slate-800">
            <button
              type="button"
              onClick={() => setView('graph')}
              className={cn(
                'inline-flex items-center gap-1.5 rounded-md px-2.5 py-1 text-xs font-medium transition-colors',
                view === 'graph'
                  ? 'bg-white text-slate-900 shadow-xs dark:bg-slate-900 dark:text-slate-100'
                  : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100',
              )}
            >
              <Network className="h-3.5 w-3.5" aria-hidden="true" />
              Graph
            </button>
            <button
              type="button"
              onClick={() => setView('table')}
              className={cn(
                'inline-flex items-center gap-1.5 rounded-md px-2.5 py-1 text-xs font-medium transition-colors',
                view === 'table'
                  ? 'bg-white text-slate-900 shadow-xs dark:bg-slate-900 dark:text-slate-100'
                  : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100',
              )}
            >
              <Table className="h-3.5 w-3.5" aria-hidden="true" />
              Table
            </button>
          </div>

          {view === 'graph' && (
            <button
              type="button"
              onClick={toggleFullscreen}
              aria-label={isFullscreen ? 'Exit Full Screen' : 'Full Screen'}
              className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs font-medium text-slate-700 shadow-xs transition-colors hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
            >
              {isFullscreen ? (
                <>
                  <Minimize2 className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Exit Full Screen</span>
                </>
              ) : (
                <>
                  <Maximize2 className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Full Screen</span>
                </>
              )}
            </button>
          )}
        </div>
      </div>

      {layout.truncated && view === 'graph' && (
        <div className="flex items-center gap-2 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-900 dark:border-amber-900/60 dark:bg-amber-950/40 dark:text-amber-200">
          <AlertTriangle className="h-4 w-4 shrink-0" aria-hidden="true" />
          <span>
            Graph canvas displays the first {layout.nodes.length} of {layout.totalNodeCount} nodes for
            rendering performance. Switch to the Table view to inspect all {layout.totalNodeCount} nodes.
          </span>
        </div>
      )}

      {view === 'graph' ? (
        <div className={cn('flex flex-col gap-2', isFullscreen && 'min-h-0 flex-1')}>
          {/* Interactive Graph Navigation Toolbar */}
          <div
            role="toolbar"
            aria-label="Dependency graph controls"
            className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-slate-200 bg-slate-50/80 px-3 py-2 dark:border-slate-800 dark:bg-slate-900/80"
          >
            <div className="flex flex-1 flex-wrap items-center gap-2 min-w-[220px]">
              <div className="relative flex-1 max-w-xs">
                <Search
                  className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-slate-400"
                  aria-hidden="true"
                />
                <input
                  type="search"
                  value={graphSearch}
                  onChange={(e) => setGraphSearch(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') {
                      e.preventDefault();
                      focusFirstSearchMatch();
                    }
                  }}
                  placeholder="Search dependencies…"
                  aria-label="Search graph dependencies"
                  className="block w-full rounded-lg border border-slate-300 bg-white py-1 pl-8 pr-3 text-xs text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-slate-100"
                />
              </div>
              {graphSearch.trim() && (
                <div className="flex items-center gap-1.5">
                  <Badge variant={searchMatchedIds.size > 0 ? 'info' : 'neutral'}>
                    {searchMatchedIds.size} match{searchMatchedIds.size === 1 ? '' : 'es'}
                  </Badge>
                  {searchMatchedIds.size > 0 && (
                    <button
                      type="button"
                      onClick={focusFirstSearchMatch}
                      className="rounded-md border border-slate-300 bg-white px-2 py-1 text-[11px] font-medium text-slate-700 hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200"
                    >
                      Focus Match
                    </button>
                  )}
                </div>
              )}
            </div>

            <div className="flex flex-wrap items-center gap-1.5">
              <ToolbarButton onClick={handleZoomIn} label="Zoom In" icon={<ZoomIn className="h-3.5 w-3.5" />} />
              <ToolbarButton onClick={handleZoomOut} label="Zoom Out" icon={<ZoomOut className="h-3.5 w-3.5" />} />
              <ToolbarButton onClick={handleFitScreen} label="Fit to Screen" icon={<Maximize className="h-3.5 w-3.5" />} />
              <ToolbarButton onClick={handleCenterGraph} label="Center Graph" icon={<Crosshair className="h-3.5 w-3.5" />} />
              <ToolbarButton onClick={handleResetView} label="Reset View" icon={<RotateCcw className="h-3.5 w-3.5" />} />
            </div>
          </div>

          {/* React Flow Canvas */}
          <div
            ref={canvasWrapperRef}
            className={cn(
              'relative overflow-hidden rounded-xl border border-slate-200 bg-slate-50 dark:border-slate-800 dark:bg-slate-950',
              isFullscreen ? 'min-h-0 flex-1' : heightClass,
            )}
          >
            <ReactFlow
              nodes={displayNodes}
              edges={displayEdges}
              nodeTypes={nodeTypes}
              onInit={setRfInstance}
              onNodeClick={(_, node) =>
                setSelectedNodeId((prev) => (prev === node.id ? null : node.id))
              }
              onPaneClick={() => setSelectedNodeId(null)}
              fitView
              fitViewOptions={{ padding: 0.18 }}
              minZoom={0.1}
              maxZoom={2.5}
              zoomOnScroll
              panOnDrag
              nodesDraggable={false}
              nodesConnectable={false}
              elementsSelectable
              onNodeClick={(_event, node) => setSelectedNodeId(node.id)}
            >
              <Background gap={22} size={1} />
              <Controls showInteractive={false} />
              <MiniMap pannable zoomable />
            </ReactFlow>
          </div>

<<<<<<< HEAD
          {selectedNode && (
            <div className="rounded-xl border border-indigo-200 bg-indigo-50/50 p-4 text-xs dark:border-indigo-900/60 dark:bg-indigo-950/30">
              <div className="flex items-start justify-between gap-3">
                <div>
                  <p className="font-mono text-sm font-semibold text-slate-900 dark:text-slate-100">
                    {selectedNode.groupId}:{selectedNode.artifactId}:{selectedNode.version ?? 'unversioned'}
                  </p>
                  <p className="mt-0.5 text-slate-600 dark:text-slate-400">
                    Scope: <span className="font-mono">{selectedNode.scope}</span> • Type:{' '}
                    <span className="font-mono">{selectedNode.type}</span> • Depth: {selectedNode.minDepth} •{' '}
                    {selectedNode.direct ? 'Direct' : 'Transitive'}
                    {selectedNode.managedVersion ? ' • Managed' : ''}
                    {!selectedNode.resolved ? ' • Unresolved' : ''}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => setSelectedNodeId(null)}
                  aria-label="Close node details"
                  className="rounded-lg p-1 text-slate-500 hover:bg-slate-200/70 hover:text-slate-900 dark:hover:bg-slate-800 dark:hover:text-slate-100"
                >
                  <X className="h-4 w-4" />
                </button>
              </div>
              {selectedNode.resolutionError && (
                <p className="mt-2 font-mono text-rose-700 dark:text-rose-300">
                  Error: {selectedNode.resolutionError}
                </p>
              )}
              {selectedNode.paths.length > 0 && (
                <div className="mt-2 space-y-1">
                  <p className="font-semibold text-slate-700 dark:text-slate-300">Dependency Paths</p>
                  <ul className="space-y-0.5 font-mono text-[11px] text-slate-600 dark:text-slate-400">
                    {selectedNode.paths.slice(0, 5).map((p, i) => (
                      <li key={i} className="break-all">{p.join(' → ')}</li>
                    ))}
                  </ul>
                </div>
              )}
            </div>
          )}

=======
          {/* Selected Node Inspector */}
          {selectionContext?.selectedNode && (
            <div
              role="region"
              aria-label="Selected dependency details"
              className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-indigo-200 bg-indigo-50/70 px-4 py-2.5 text-xs dark:border-indigo-900 dark:bg-indigo-950/40"
            >
              <div className="flex flex-wrap items-center gap-2">
                <span className="font-semibold text-indigo-950 dark:text-indigo-100">Selected:</span>
                <code className="font-mono font-semibold text-indigo-900 dark:text-indigo-200">
                  {selectionContext.selectedNode.data.fullCoordinate}
                </code>
                <Badge variant="info">
                  {selectionContext.selectedNode.data.direct ? 'Direct' : 'Transitive'}
                </Badge>
                <Badge variant="neutral">scope: {selectionContext.selectedNode.data.scope}</Badge>
                <Badge variant="neutral">depth: {selectionContext.selectedNode.data.depth}</Badge>
                <span className="text-slate-600 dark:text-slate-300">
                  {selectionContext.incomingCount} incoming • {selectionContext.outgoingCount} outgoing
                </span>
              </div>
              <button
                type="button"
                onClick={() => setSelectedNodeId(null)}
                aria-label="Clear selected dependency"
                className="inline-flex items-center gap-1 rounded-md px-2 py-1 text-slate-600 hover:bg-indigo-100 dark:text-slate-300 dark:hover:bg-indigo-900/60"
              >
                <X className="h-3.5 w-3.5" />
                Clear
              </button>
            </div>
          )}

          {/* Legend */}
>>>>>>> 7e313332eec4c1662468507dbd871627f2fd948f
          <div className="flex flex-wrap items-center gap-x-4 gap-y-1.5 text-xs text-slate-600 dark:text-slate-400">
            <LegendSwatch className="border-indigo-600 bg-indigo-50" label="Root module" />
            <LegendSwatch className="border-slate-400 border-l-4 border-l-indigo-500 bg-white" label="Direct" />
            <LegendSwatch className="border-dashed border-slate-300 bg-slate-50" label="Transitive" />
            <LegendSwatch className="border-emerald-500 bg-emerald-50" label="Added" />
            <LegendSwatch className="border-rose-500 bg-rose-50" label="Removed" />
            <LegendSwatch className="border-sky-500 bg-sky-50" label="Modified" />
            <LegendSwatch className="border-amber-500 bg-amber-50" label="Conflict" />
            <LegendSwatch className="border-dashed border-rose-600 bg-rose-50" label="Unresolved" />
            <span className="text-slate-500">
              Solid arrow = direct • dashed arrow = transitive / omitted • click node to highlight connections
            </span>
          </div>
        </div>
      ) : (
        <div className="space-y-3">
          <input
            type="search"
            value={tableFilter}
            onChange={(e) => setTableFilter(e.target.value)}
            placeholder="Filter dependencies by groupId, artifactId, version, or scope…"
            aria-label="Filter dependency graph table"
            className="block w-full max-w-md rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-slate-100"
          />
          <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-800">
            <table className="min-w-full divide-y divide-slate-200 text-sm dark:divide-slate-800">
              <thead className="bg-slate-50 text-left text-xs font-semibold uppercase tracking-wide text-slate-500 dark:bg-slate-900 dark:text-slate-400">
                <tr>
                  <th className="px-3 py-2.5">Coordinate</th>
                  <th className="px-3 py-2.5">Version</th>
                  <th className="px-3 py-2.5">Scope</th>
                  <th className="px-3 py-2.5">Type</th>
                  <th className="px-3 py-2.5">Depth</th>
                  <th className="px-3 py-2.5">Flags</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 bg-white dark:divide-slate-800 dark:bg-slate-950/60">
<<<<<<< HEAD
                {paginatedNodes.map((node) => (
=======
                {filteredTableNodes.map((node) => (
>>>>>>> 7e313332eec4c1662468507dbd871627f2fd948f
                  <tr key={node.nodeId} className="hover:bg-slate-50 dark:hover:bg-slate-900/50">
                    <td className="px-3 py-2 font-mono text-xs text-slate-900 dark:text-slate-100">
                      {node.groupId}:{node.artifactId}
                      {node.classifier ? `:${node.classifier}` : ''}
                    </td>
                    <td className="px-3 py-2 font-mono text-xs">{node.version ?? '—'}</td>
                    <td className="px-3 py-2 text-xs">{node.scope}</td>
                    <td className="px-3 py-2 text-xs">{node.type}</td>
                    <td className="px-3 py-2 text-xs tabular-nums">{node.minDepth}</td>
                    <td className="px-3 py-2">
                      <div className="flex flex-wrap gap-1">
                        {node.direct && <Badge variant="info">direct</Badge>}
                        {node.optional && <Badge variant="neutral">optional</Badge>}
                        {node.managedVersion && <Badge variant="purple">managed</Badge>}
                        {!node.resolved && <Badge variant="danger">unresolved</Badge>}
                      </div>
                    </td>
                  </tr>
                ))}
                {filteredTableNodes.length === 0 && (
                  <tr>
                    <td colSpan={6} className="px-3 py-6 text-center text-sm text-slate-500">
                      No nodes match &ldquo;{tableFilter}&rdquo;.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
          <Pagination
            page={page}
            pageSize={PAGE_SIZE}
            totalItems={filteredNodes.length}
            onPageChange={setPage}
          />
        </div>
      )}
    </div>
  );
}

function ToolbarButton({
  onClick,
  label,
  icon,
}: {
  onClick: () => void;
  label: string;
  icon: React.ReactNode;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      aria-label={label}
      title={label}
      className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-2 py-1 text-xs font-medium text-slate-700 transition-colors hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
    >
      {icon}
      <span className="hidden sm:inline">{label}</span>
    </button>
  );
}

function LegendSwatch({ className, label }: { className: string; label: string }) {
  return (
    <span className="inline-flex items-center gap-1.5">
      <span className={cn('h-3 w-3 rounded-sm border-2', className)} aria-hidden="true" />
      <span>{label}</span>
    </span>
  );
}
