import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import type { CSSProperties } from 'react'
import { Handle, Position, NodeResizeControl, useNodeId, useUpdateNodeInternals, useReactFlow } from '@xyflow/react'
import '../../../../styles/flow-ui.css'
import { normalizeConditionNodeData, type ConditionNodeData } from '../../model/recipeConditionData'
import { CONDITION_HANDLES, DEFAULT_NODE_SIZE } from '../../model/recipeNodeTypes'
import { useNodeHandleSides, useRecipeProcessGraphContext } from '../context/RecipeProcessGraphContext'

type ConditionNodeProps = {
  selected: boolean
  style?: CSSProperties
  width?: number
  height?: number
  data: ConditionNodeData
}

const DIAMOND_RADIUS = 8

const SIDE_POSITION = { top: Position.Top, bottom: Position.Bottom, left: Position.Left, right: Position.Right } as const

const toNumber = (value: unknown, fallback: number) => {
  if (typeof value === 'number' && Number.isFinite(value)) return value
  if (typeof value === 'string') {
    const parsed = Number.parseFloat(value)
    if (Number.isFinite(parsed)) return parsed
  }
  return fallback
}

export default function RecipeConditionNode({ selected, style: nodeStyle, data, width: nodeWidth, height: nodeHeight }: ConditionNodeProps) {
  const nodeId = useNodeId()
  const updateNodeInternals = useUpdateNodeInternals()
  const { updateNode } = useReactFlow()
  // Undefined (no-op) outside a RecipeProcessGraphProvider — only RecipeProcessCanvas's resize-undo
  // tracking cares.
  const { onNodeResizeStart, onNodeResizeEnd } = useRecipeProcessGraphContext()
  // Which tip each handle sits on — derived on the canvas from where the neighbours are.
  const handleSides = useNodeHandleSides(nodeId)
  const normalized = normalizeConditionNodeData(data)
  const condition = normalized.condition
  const width = toNumber(nodeWidth, toNumber(nodeStyle?.width, DEFAULT_NODE_SIZE.condition.width))
  const height = toNumber(nodeHeight, toNumber(nodeStyle?.height, DEFAULT_NODE_SIZE.condition.height))
  const size = Math.min(width, height)
  const diamondSize = size * 0.72
  // Center-to-tip distance of the rotated square (half its diagonal, less what the rounded corners
  // cut off). Handles are placed from this rather than at the box's edges, so edges meet the
  // diamond's tips — on the node's center lines — whatever the box's shape mid-resize.
  const tipDistance = diamondSize * Math.SQRT1_2 - DIAMOND_RADIUS * (Math.SQRT2 - 1)
  const centeredHandle = { transform: 'translate(-50%, -50%)', right: 'auto', bottom: 'auto' } as const
  const tipStyle = (side: keyof typeof SIDE_POSITION) => ({
    ...centeredHandle,
    ...(side === 'top' && { top: height / 2 - tipDistance, left: '50%' }),
    ...(side === 'bottom' && { top: height / 2 + tipDistance, left: '50%' }),
    ...(side === 'left' && { top: '50%', left: width / 2 - tipDistance }),
    ...(side === 'right' && { top: '50%', left: width / 2 + tipDistance }),
  })

  const titleRef = useRef<HTMLDivElement | null>(null)
  const notesRef = useRef<HTMLDivElement | null>(null)
  const collapsedSizeRef = useRef<{ width: number; height: number } | null>(null)
  const [isExpanded, setIsExpanded] = useState(false)
  const [shouldShowReadMore, setShouldShowReadMore] = useState(false)

  // Expanded state grows the whole node (like zooming in on this node only) so clamped text can show in full.
  const contentMaxWidth = isExpanded ? Math.max(120, Math.round(diamondSize * 0.9)) : Math.max(56, Math.round(diamondSize * 0.78))
  const contentPaddingX = Math.max(4, Math.round(diamondSize * 0.06))
  const iconFontSize = Math.max(12, Math.min(28, Math.round(diamondSize * 0.2)))
  const titleFontSize = Math.max(8, Math.min(18, Math.round(diamondSize * 0.12)))
  const notesFontSize = Math.max(7, Math.min(14, Math.round(diamondSize * 0.09)))
  const notesMarginTop = Math.max(1, Math.round(diamondSize * 0.02))

  const checkOverflow = useCallback(() => {
    const titleOverflow = titleRef.current ? titleRef.current.scrollHeight > titleRef.current.clientHeight + 1 : false
    const notesOverflow = notesRef.current ? notesRef.current.scrollHeight > notesRef.current.clientHeight + 1 : false
    setShouldShowReadMore(titleOverflow || notesOverflow)
  }, [])

  const syncNodeLayout = useCallback(() => {
    if (nodeId) {
      updateNodeInternals(nodeId)
    }
    checkOverflow()
  }, [nodeId, updateNodeInternals, checkOverflow])

  useLayoutEffect(() => {
    syncNodeLayout()
  }, [syncNodeLayout, width, height, normalized.title, condition.notes, isExpanded, handleSides.target, handleSides.source, handleSides.no])

  useEffect(() => {
    const titleElement = titleRef.current
    const notesElement = notesRef.current
    if (!titleElement && !notesElement) return

    const observer = new ResizeObserver(() => checkOverflow())
    if (titleElement) observer.observe(titleElement)
    if (notesElement) observer.observe(notesElement)

    return () => observer.disconnect()
  }, [checkOverflow])

  const handleToggleExpand = useCallback(() => {
    if (!nodeId) return

    if (!isExpanded) {
      collapsedSizeRef.current = { width, height }
      const expandedSize = Math.min(Math.max(size * 1.8, 220), 380)
      updateNode(nodeId, { width: expandedSize, height: expandedSize })
      setIsExpanded(true)
    } else {
      const restored = collapsedSizeRef.current ?? { ...DEFAULT_NODE_SIZE.condition }
      updateNode(nodeId, { width: restored.width, height: restored.height })
      setIsExpanded(false)
    }

    requestAnimationFrame(() => syncNodeLayout())
  }, [height, isExpanded, nodeId, size, syncNodeLayout, updateNode, width])

  return (
    <div
      style={{
        width,
        height,
        position: 'relative',
      }}
      className="flex items-center justify-center"
    >
      {selected && (
        <NodeResizeControl
          nodeId={nodeId ?? undefined}
          minWidth={140}
          minHeight={140}
          keepAspectRatio
          onResizeStart={() => { if (nodeId) onNodeResizeStart?.(nodeId) }}
          onResize={() => syncNodeLayout()}
          onResizeEnd={() => {
            syncNodeLayout()
            if (nodeId) onNodeResizeEnd?.(nodeId)
          }}
          className="flow-node-resize-handle"
          position="bottom-right"
          style={{
            background: '#d97706',
            border: '2px solid #fff',
            borderRadius: '999px',
            boxShadow: '0 0 0 2px rgba(217, 119, 6, 0.25)',
            zIndex: 30,
          }}
        />
      )}
      {/* Diamond shape via rotated square */}
      <div
        className="condition-node-diamond"
        style={{
          position: 'absolute',
          width: diamondSize,
          height: diamondSize,
          background: selected
            ? 'linear-gradient(135deg, #fef3c7, #fde68a)'
            : 'linear-gradient(135deg, #fffbeb, #fef3c7)',
          border: `2px solid ${selected ? '#d97706' : '#fcd34d'}`,
          borderRadius: DIAMOND_RADIUS,
          transform: 'rotate(45deg)',
          boxShadow: selected
            ? '0 0 0 3px #d9770622, 0 4px 16px rgba(217,119,6,0.15)'
            : '0 2px 8px rgba(217,119,6,0.1)',
          // Never width/height: an animated size trails the instantly-moved handles while resizing.
          transition: 'background 0.18s, border-color 0.18s, box-shadow 0.18s',
        }}
      />

      {/* Inner label */}
      <div
        style={{
          position: 'relative',
          zIndex: 2,
          textAlign: 'center',
          padding: `0 ${contentPaddingX}px`,
          maxWidth: contentMaxWidth,
        }}
      >
        <div style={{ fontSize: iconFontSize, marginBottom: 2 }}>🔀</div>
        <div
          ref={titleRef}
          style={{
            fontSize: titleFontSize,
            fontWeight: 700,
            color: '#92400e',
            lineHeight: 1.2,
            letterSpacing: '-0.01em',
            display: isExpanded ? 'block' : '-webkit-box',
            WebkitLineClamp: isExpanded ? undefined : 2,
            WebkitBoxOrient: isExpanded ? undefined : 'vertical',
            overflow: isExpanded ? 'visible' : 'hidden',
            textOverflow: isExpanded ? 'clip' : 'ellipsis',
            wordBreak: 'break-word',
          }}
        >
          {normalized.title || 'Condition?'}
        </div>
        {condition.notes && (
          <div
            ref={notesRef}
            style={{
              fontSize: notesFontSize,
              color: '#b45309',
              marginTop: notesMarginTop,
              lineHeight: 1.2,
              display: isExpanded ? 'block' : '-webkit-box',
              WebkitLineClamp: isExpanded ? undefined : 2,
              WebkitBoxOrient: isExpanded ? undefined : 'vertical',
              overflow: isExpanded ? 'visible' : 'hidden',
              textOverflow: isExpanded ? 'clip' : 'ellipsis',
              wordBreak: 'break-word',
            }}
          >
            {condition.notes}
          </div>
        )}
        {(shouldShowReadMore || isExpanded) && (
          <button
            type="button"
            onClick={handleToggleExpand}
            className="nodrag"
            style={{
              marginTop: notesMarginTop,
              border: 'none',
              background: 'transparent',
              color: '#b45309',
              fontSize: Math.max(8, notesFontSize - 1),
              fontWeight: 700,
              cursor: 'pointer',
              padding: 0,
              textDecoration: 'underline',
            }}
          >
            {isExpanded ? 'Collapse' : 'Read more'}
          </button>
        )}
      </div>

      {/* Handles — incoming, Yes and No, each on a diamond tip. Which tip follows the flow around the
          node (top/right/left by default); the ids, and so every stored edge, never change. */}
      <Handle
        id="condition-target"
        type="target"
        position={SIDE_POSITION[handleSides.target]}
        style={{
          width: 10, height: 10,
          background: '#d97706',
          border: '2px solid white',
          boxShadow: '0 0 0 1.5px #d97706',
          ...tipStyle(handleSides.target),
        }}
      />

      <Handle
        id={CONDITION_HANDLES.yes}
        type="source"
        position={SIDE_POSITION[handleSides.source]}
        style={{
          width: 10, height: 10,
          background: '#16a34a',
          border: '2px solid white',
          boxShadow: '0 0 0 1.5px #16a34a',
          ...tipStyle(handleSides.source),
        }}
      />

      <Handle
        id={CONDITION_HANDLES.no}
        type="source"
        position={SIDE_POSITION[handleSides.no]}
        style={{
          width: 10, height: 10,
          background: '#dc2626',
          border: '2px solid white',
          boxShadow: '0 0 0 1.5px #dc2626',
          ...tipStyle(handleSides.no),
        }}
      />

      <div
        style={{
          // Below the box's right corner rather than its center, so an edge leaving the bottom tip
          // never runs through it.
          position: 'absolute',
          bottom: -20,
          right: 0,
          fontSize: 9,
          fontWeight: 700,
          color: condition.expectedResult === 'success' ? '#166534' : '#9f1239',
          background: condition.expectedResult === 'success' ? '#dcfce7' : '#ffe4e6',
          border: condition.expectedResult === 'success' ? '1px solid #86efac' : '1px solid #fda4af',
          borderRadius: 999,
          padding: '1px 6px',
          whiteSpace: 'nowrap',
        }}
      >
        Expect: {condition.expectedResult === 'success' ? 'Success' : 'Failure'}
      </div>
    </div>
  )
}