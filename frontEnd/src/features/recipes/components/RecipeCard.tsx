import { useState } from 'react'
import type { Recipe } from '../../../api'
import ActionMenu, { type ActionMenuItem } from '../../../shared/components/ActionMenu'
import { ImageZoomButton } from '../../../shared/components/image-viewer/ZoomableImage'
import { formatDate } from '../../../shared/format/date'

type RecipeCardProps = {
  recipe: Recipe
  /** The user's own recipe, or someone else's public one. */
  variant: 'mine' | 'discover'
  /** Why the AI picked it, shown in place of the description. */
  reason?: string | null
  /** Opens the recipe to read (its Recipe Process). */
  onOpen: () => void
  // Own recipes: everything else lives in the card's ⋯ menu.
  onEditInEditor?: () => void
  onEditDetails?: () => void
  onDelete?: () => void
  onToggleVisibility?: () => void
  /** Public recipes: share a link anyone can open. */
  onShare?: () => void
  // Discover
  onAddToMyRecipes?: () => void
  /** Discover: the user's own copy of this recipe, if they already added it. */
  ownCopyId?: number | null
  /** Opens the user's own copy (shown instead of "Add" once they have one). */
  onOpenOwnCopy?: () => void
  /** An "Add" for this card is in progress. */
  adding?: boolean
}

export default function RecipeCard({
  recipe,
  variant,
  reason,
  onOpen,
  onEditInEditor,
  onEditDetails,
  onDelete,
  onToggleVisibility,
  onShare,
  onAddToMyRecipes,
  ownCopyId,
  onOpenOwnCopy,
  adding = false,
}: RecipeCardProps) {
  // A pan stands in when there is no picture or it fails to load.
  const [failedThumbnail, setFailedThumbnail] = useState<string | null>(null)
  const showThumbnail = Boolean(recipe.thumbnailUrl) && recipe.thumbnailUrl !== failedThumbnail
  const isPublic = recipe.visibility === 'PUBLIC'
  // Own recipes are listed once each, as their main version.
  const hasVersions = variant === 'mine' && (recipe.versionCount ?? 1) > 1

  const menuItems: ActionMenuItem[] = variant === 'mine'
    ? [
        ...(onEditInEditor ? [{ label: '🧩 Edit steps', onSelect: onEditInEditor }] : []),
        ...(onToggleVisibility ? [{ label: isPublic ? '🔒 Make private' : '🌐 Make public', onSelect: onToggleVisibility }] : []),
        ...(isPublic && onShare ? [{ label: '📤 Share', onSelect: onShare }] : []),
        ...(onEditDetails ? [{ label: '✏️ Edit name & description', onSelect: onEditDetails }] : []),
        ...(onDelete ? [{ label: '🗑️ Delete recipe', onSelect: onDelete, danger: true }] : []),
      ]
    : onShare ? [{ label: '📤 Share', onSelect: onShare }] : []

  return (
    <article className="recipe-card group">
      {/* The whole card opens the recipe in read mode. */}
      <button
        type="button"
        onClick={onOpen}
        className="recipe-card-content"
        aria-label={`Open ${recipe.name}`}
      >
        <div className="recipe-card-image">
          {showThumbnail ? (
            <img
              src={recipe.thumbnailUrl!}
              alt=""
              className="recipe-card-thumbnail"
              loading="lazy"
              onError={() => setFailedThumbnail(recipe.thumbnailUrl ?? null)}
            />
          ) : (
            <div className="recipe-card-image-placeholder" aria-hidden="true">🍳</div>
          )}
        </div>

        <div className="recipe-card-body">
          <h3 className="line-clamp-1 text-base font-bold text-[var(--flow-text)]">
            {recipe.name}
          </h3>

          {reason ? (
            <p className="recipe-card-reason"><span aria-hidden="true">✨</span> {reason}</p>
          ) : recipe.description?.trim() && (
            <p className="recipe-card-description">
              {recipe.description}
            </p>
          )}

          {(recipe.createdAt || recipe.copiedFromRecipeId != null || hasVersions) && (
            <span className="recipe-card-meta">
              {recipe.createdAt && formatDate(recipe.createdAt)}
              {variant === 'mine' && recipe.copiedFromRecipeId != null && (
                <>{recipe.createdAt ? ' · ' : ''}Added from Discover</>
              )}
              {hasVersions && (
                <>{recipe.createdAt || recipe.copiedFromRecipeId != null ? ' · ' : ''}{recipe.versionCount} versions (showing v{recipe.versionNumber ?? 1})</>
              )}
            </span>
          )}
        </div>
      </button>

      {/* Overlays on the image corners — siblings of the open-button, so they never open the recipe. */}
      {showThumbnail && (
        <div className="recipe-card-zoom-anchor">
          <ImageZoomButton src={recipe.thumbnailUrl!} alt={recipe.name} caption={recipe.name} />
        </div>
      )}
      {variant === 'mine' && (
        <span
          className={`recipe-card-visibility${isPublic ? ' is-public' : ''}`}
          title={isPublic ? 'Public: anyone can find it in Discover' : 'Private: only you can see it'}
        >
          <span aria-hidden="true">{isPublic ? '🌐' : '🔒'}</span>
          {isPublic ? 'Public' : 'Private'}
        </span>
      )}

      {menuItems.length > 0 && (
        <ActionMenu
          items={menuItems}
          label={`More actions for ${recipe.name}`}
          className="recipe-card-actions"
        />
      )}

      {variant === 'discover' && (
        <div className="recipe-card-footer">
          {ownCopyId != null ? (
            <button
              type="button"
              onClick={onOpenOwnCopy}
              className="recipe-card-order-button"
              title="You already added this recipe: open your copy"
            >
              ✓ In your recipes · Open
            </button>
          ) : (
            <button
              type="button"
              onClick={onAddToMyRecipes}
              disabled={adding}
              className="recipe-card-order-button"
              title="Add your own private copy, which you can change"
            >
              {adding ? 'Adding…' : '+ Add to my recipes'}
            </button>
          )}
        </div>
      )}
    </article>
  )
}
