import { MarkerType, type Edge, type Node } from '@xyflow/react';
import type { DependencyNodeInfo, ModuleDependencyGraph } from '../../types/api';

export type NodeChangeStatus =
  | 'root'
  | 'added'
  | 'removed'
  | 'modified'
  | 'conflict'
  | 'unresolved'
  | 'direct'
  | 'transitive';

export interface GraphNodeData extends Record<string, unknown> {
  label: string;
  coordinate: string;
  fullCoordinate: string;
  groupId: string;
  artifactId: string;
  version: string | null;
  type: string;
  classifier: string;
  scope: string;
  depth: number;
  direct: boolean;
  optional: boolean;
  resolved: boolean;
  managedVersion: boolean;
  managedScope: boolean;
  resolutionError: string | null;
  status: NodeChangeStatus;
}

export interface GraphLayoutResult {
  nodes: Node<GraphNodeData>[];
  edges: Edge[];
  totalNodeCount: number;
  totalEdgeCount: number;
  truncated: boolean;
}

export const MAX_RENDERED_NODES = 120;
const COLUMN_WIDTH = 340;
const ROW_HEIGHT = 124;

function getArtifactKey(node: DependencyNodeInfo): string {
  return node.classifier
    ? `${node.groupId}:${node.artifactId}:${node.type}:${node.classifier}`
    : `${node.groupId}:${node.artifactId}:${node.type}`;
}

export function buildFlowGraph(
  moduleGraph: ModuleDependencyGraph,
  options?: {
    addedKeys?: Set<string>;
    removedKeys?: Set<string>;
    modifiedKeys?: Set<string>;
    conflictKeys?: Set<string>;
    maxNodes?: number;
  },
): GraphLayoutResult {
  const maxNodes = options?.maxNodes ?? MAX_RENDERED_NODES;
  const addedKeys = options?.addedKeys ?? new Set<string>();
  const removedKeys = options?.removedKeys ?? new Set<string>();
  const modifiedKeys = options?.modifiedKeys ?? new Set<string>();
  const conflictKeys = options?.conflictKeys ?? new Set<string>();

  const totalNodeCount = moduleGraph.nodes.length;
  const totalEdgeCount = moduleGraph.edges.length;

  const sortedNodes = [...moduleGraph.nodes].sort((a, b) => {
    const aRoot = a.nodeId === moduleGraph.rootNodeId ? -1 : 0;
    const bRoot = b.nodeId === moduleGraph.rootNodeId ? -1 : 0;
    if (aRoot !== bRoot) return aRoot - bRoot;
    if (a.minDepth !== b.minDepth) return a.minDepth - b.minDepth;
    return a.nodeId.localeCompare(b.nodeId);
  });

  const visibleNodes = sortedNodes.slice(0, maxNodes);
  const visibleNodeIds = new Set(visibleNodes.map((n) => n.nodeId));
  const truncated = totalNodeCount > visibleNodes.length;

  // Build parent lookup for barycenter ordering to reduce edge crossings
  const parentsByChild = new Map<string, string[]>();
  for (const edge of moduleGraph.edges) {
    if (visibleNodeIds.has(edge.parentNodeId) && visibleNodeIds.has(edge.childNodeId)) {
      const list = parentsByChild.get(edge.childNodeId) ?? [];
      list.push(edge.parentNodeId);
      parentsByChild.set(edge.childNodeId, list);
    }
  }

  // Group visible nodes by depth column for deterministic layered layout
  const byDepth = new Map<number, DependencyNodeInfo[]>();
  for (const node of visibleNodes) {
    const depth = node.nodeId === moduleGraph.rootNodeId ? 0 : Math.max(1, node.minDepth);
    const list = byDepth.get(depth) ?? [];
    list.push(node);
    byDepth.set(depth, list);
  }

  const depths = [...byDepth.keys()].sort((a, b) => a - b);
  const rowIndexByNodeId = new Map<string, number>();

  for (const depth of depths) {
    const layer = byDepth.get(depth) ?? [];
    if (depth > 0) {
      layer.sort((a, b) => {
        const aParents = parentsByChild.get(a.nodeId) ?? [];
        const bParents = parentsByChild.get(b.nodeId) ?? [];
        const aAvg =
          aParents.length > 0
            ? aParents.reduce((sum, p) => sum + (rowIndexByNodeId.get(p) ?? 0), 0) / aParents.length
            : Number.MAX_SAFE_INTEGER;
        const bAvg =
          bParents.length > 0
            ? bParents.reduce((sum, p) => sum + (rowIndexByNodeId.get(p) ?? 0), 0) / bParents.length
            : Number.MAX_SAFE_INTEGER;
        if (aAvg !== bAvg) return aAvg - bAvg;
        return a.nodeId.localeCompare(b.nodeId);
      });
    }
    layer.forEach((node, idx) => rowIndexByNodeId.set(node.nodeId, idx));
  }

  const maxRows = Math.max(1, ...[...byDepth.values()].map((list) => list.length));
  const flowNodes: Node<GraphNodeData>[] = [];

  for (const depth of depths) {
    const layer = byDepth.get(depth) ?? [];
    const totalLayerHeight = layer.length * ROW_HEIGHT;
    const startY = (maxRows * ROW_HEIGHT - totalLayerHeight) / 2;

    layer.forEach((node, rowIdx) => {
      const key = getArtifactKey(node);
      let status: NodeChangeStatus = node.direct ? 'direct' : 'transitive';
      if (node.nodeId === moduleGraph.rootNodeId) {
        status = 'root';
      } else if (!node.resolved) {
        status = 'unresolved';
      } else if (conflictKeys.has(key) || conflictKeys.has(`${node.groupId}:${node.artifactId}`)) {
        status = 'conflict';
      } else if (addedKeys.has(key)) {
        status = 'added';
      } else if (removedKeys.has(key)) {
        status = 'removed';
      } else if (modifiedKeys.has(key)) {
        status = 'modified';
      }

      const fullCoord = [
        node.groupId,
        node.artifactId,
        node.type || 'jar',
        node.classifier || null,
        node.version || null,
      ]
        .filter(Boolean)
        .join(':');

      flowNodes.push({
        id: node.nodeId,
        type: 'dependencyNode',
        position: { x: depth * COLUMN_WIDTH, y: startY + rowIdx * ROW_HEIGHT },
        data: {
          label: node.artifactId,
          coordinate: `${node.groupId}:${node.artifactId}`,
          fullCoordinate: fullCoord,
          groupId: node.groupId,
          artifactId: node.artifactId,
          version: node.version,
          type: node.type,
          classifier: node.classifier,
          scope: node.scope,
          depth: node.minDepth,
          direct: node.direct,
          optional: node.optional,
          resolved: node.resolved,
          managedVersion: node.managedVersion,
          managedScope: node.managedScope,
          resolutionError: node.resolutionError,
          status,
        },
      });
    });
  }

  const flowEdges: Edge[] = [];
  moduleGraph.edges.forEach((edge, idx) => {
    if (!visibleNodeIds.has(edge.parentNodeId) || !visibleNodeIds.has(edge.childNodeId)) {
      return;
    }

    const isConflict = edge.outcome === 'OMITTED_FOR_CONFLICT';
    const isUnresolved = edge.outcome === 'UNRESOLVED';
    const isDuplicate = edge.outcome === 'OMITTED_FOR_DUPLICATE';
    const isTransitive = edge.depth > 1;

    const stroke = isConflict
      ? '#d97706'
      : isUnresolved
        ? '#e11d48'
        : isDuplicate
          ? '#94a3b8'
          : isTransitive
            ? '#64748b'
            : '#4f46e5';

    flowEdges.push({
      id: `${edge.parentNodeId}->${edge.childNodeId}-${idx}`,
      source: edge.parentNodeId,
      target: edge.childNodeId,
      type: 'smoothstep',
      animated: false,
      style: {
        stroke,
        strokeWidth: isTransitive || isDuplicate ? 1.5 : 2,
        strokeDasharray: isConflict || isDuplicate || isTransitive ? '6 4' : undefined,
      },
      markerEnd: {
        type: MarkerType.ArrowClosed,
        color: stroke,
        width: 15,
        height: 15,
      },
      label: isConflict
        ? `omitted (${edge.declaredVersion ?? '?'})`
        : isUnresolved
          ? 'unresolved'
          : undefined,
      labelStyle: { fontSize: 10, fontWeight: 500, fill: stroke },
      labelBgStyle: { fill: '#ffffff', fillOpacity: 0.85 },
      labelBgPadding: [4, 2],
      labelBgBorderRadius: 3,
    });
  });

  return {
    nodes: flowNodes,
    edges: flowEdges,
    totalNodeCount,
    totalEdgeCount,
    truncated,
  };
}
