import { useNavigate } from 'react-router-dom'
import KitchenHomePage from '../../features/kitchen/home/KitchenHomePage'
import { recipeToolPath } from '../../features/recipe-tool'
import { useSignedIn } from '../session/signedIn'

/** The Kitchen home; a recipe opens to read. */
export default function KitchenHomeRoute() {
  const { user } = useSignedIn()
  const navigate = useNavigate()
  return (
    <KitchenHomePage
      userId={user.id}
      userName={user.name}
      onOpenRecipe={(recipeId) => navigate(recipeToolPath(recipeId, 'process'))}
    />
  )
}
