package fr.velogo.app.nav

import fr.velogo.core.geo.Geo
import fr.velogo.core.geo.LatLon

/** Un point posé pour tracer un itinéraire (endroit touché sur la carte, adresse trouvée, ou sa propre position). */
data class PlanPoint(val position: LatLon, val label: String)

/**
 * Le tracé qu'on dessine au doigt : les points posés, dans l'ordre (le premier est le départ), et s'il revient à
 * son point de départ. Tout ce qui le modifie rend un nouveau tracé : l'historique ([SketchHistory]) n'a qu'à les
 * empiler pour annuler et rétablir.
 *
 * Rien d'Android ici : c'est la partie de la création d'itinéraire qui se vérifie par des tests ordinaires.
 */
data class Sketch(val points: List<PlanPoint> = emptyList(), val loop: Boolean = false) {

    /** Les tronçons à calculer : d'un point au suivant, et du dernier au premier quand le tracé boucle. */
    val legs: List<Pair<LatLon, LatLon>>
        get() {
            if (points.size < 2) return emptyList()
            val pairs = points.zipWithNext { a, b -> a.position to b.position }
            return if (loop) pairs + (points.last().position to points.first().position) else pairs
        }

    /** Il y a de quoi tracer : au moins deux points. */
    val isRoutable: Boolean get() = points.size >= 2

    /** Départ, étapes et arrivée, tels qu'on les demande au calcul de l'itinéraire entier. */
    val waypoints: List<LatLon>
        get() = points.map { it.position } + if (loop && points.size >= 2) listOf(points.first().position) else emptyList()

    /** Un point de plus au bout du tracé. Une boucle le reste : elle reviendra au départ après ce point-là. */
    fun add(point: PlanPoint): Sketch = if (points.size >= MAX_POINTS) this else copy(points = points + point)

    /**
     * Un point de plus au milieu du tronçon [leg] (celui qui part du point de même rang) : l'itinéraire passera
     * par là. Pour le tronçon qui referme une boucle, c'est un point de plus avant le retour au départ.
     */
    fun insert(leg: Int, point: PlanPoint): Sketch {
        if (points.size >= MAX_POINTS || leg !in legs.indices) return this
        return copy(points = points.toMutableList().apply { add(leg + 1, point) })
    }

    fun move(index: Int, point: PlanPoint): Sketch =
        if (index !in points.indices) this else copy(points = points.toMutableList().apply { this[index] = point })

    /** Retire un point. Avec un seul point restant, il n'y a plus de boucle possible. */
    fun remove(index: Int): Sketch {
        if (index !in points.indices) return this
        val kept = points.filterIndexed { i, _ -> i != index }
        return copy(points = kept, loop = loop && kept.size >= 2)
    }

    /** Boucle : après le dernier point, l'itinéraire revient au départ. Il faut au moins deux points. */
    fun withLoop(enabled: Boolean): Sketch = copy(loop = enabled && points.size >= 2)

    /**
     * L'autre sens. Un aller simple part de l'ancienne arrivée ; une boucle garde son départ et passe par ses
     * points dans l'ordre inverse.
     */
    fun reversed(): Sketch = when {
        points.size < 2 -> this
        loop -> copy(points = listOf(points.first()) + points.drop(1).reversed())
        else -> copy(points = points.reversed())
    }

    /** Le même tracé, un point renommé (l'adresse retrouvée après coup pour un endroit touché sur la carte). */
    fun renamed(position: LatLon, from: String, to: String): Sketch =
        copy(points = points.map { if (it.position == position && it.label == from) it.copy(label = to) else it })

    companion object {
        /** Bien assez pour dessiner un parcours, et de quoi borner le temps de calcul. */
        const val MAX_POINTS = 60
    }
}

/** L'historique d'un tracé : chaque modification s'y empile, pour pouvoir l'annuler puis la rétablir. */
class SketchHistory(private val limit: Int = 200) {
    var current: Sketch = Sketch()
        private set

    private val past = ArrayDeque<Sketch>()
    private val future = ArrayDeque<Sketch>()

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    /** Remplace le tracé par [next]. Sans effet, et sans rien empiler, s'il est identique. Vrai s'il a changé. */
    fun apply(next: Sketch): Boolean {
        if (next == current) return false
        past.addLast(current)
        if (past.size > limit) past.removeFirst()
        future.clear()
        current = next
        return true
    }

    /**
     * Remplace le tracé sans que cela compte comme une modification à annuler (un point qui reçoit son nom). Ce
     * que [transform] change s'applique aussi aux tracés déjà empilés, pour qu'ils ne reviennent pas sans.
     */
    fun amend(transform: (Sketch) -> Sketch) {
        current = transform(current)
        for (i in past.indices) past[i] = transform(past[i])
        for (i in future.indices) future[i] = transform(future[i])
    }

    fun undo(): Boolean {
        val previous = past.removeLastOrNull() ?: return false
        future.addLast(current)
        current = previous
        return true
    }

    fun redo(): Boolean {
        val next = future.removeLastOrNull() ?: return false
        past.addLast(current)
        current = next
        return true
    }

    /** Repart d'un tracé donné, sans passé. */
    fun reset(sketch: Sketch = Sketch()) {
        past.clear()
        future.clear()
        current = sketch
    }
}

/** Ce qu'un appui sur la carte désigne dans le tracé. */
sealed interface SketchHit {
    /** Un point posé : on peut le déplacer ou le retirer. */
    data class Point(val index: Int) : SketchHit

    /** Le tracé lui-même, sur le tronçon de ce rang : on peut y faire passer l'itinéraire ailleurs. */
    data class Leg(val index: Int) : SketchHit

    /** La carte, à côté de tout : c'est là que va le prochain point. */
    data object Map : SketchHit
}

/**
 * Ce que désigne un appui en [tap], à [toleranceM] près (la largeur d'un doigt, convertie en mètres par la carte) :
 * d'abord un point posé, le plus proche ; sinon le tracé d'un tronçon ([legLines], un tracé par tronçon, vide s'il
 * n'est pas encore calculé) ; sinon rien, et l'appui pose un nouveau point.
 */
fun sketchHit(points: List<LatLon>, legLines: List<List<LatLon>>, tap: LatLon, toleranceM: Double): SketchHit {
    var nearest = -1
    var nearestM = toleranceM
    for ((index, point) in points.withIndex()) {
        val d = Geo.distanceM(tap, point)
        if (d <= nearestM) {
            nearestM = d
            nearest = index
        }
    }
    if (nearest >= 0) return SketchHit.Point(nearest)

    var leg = -1
    var legM = toleranceM
    for ((index, line) in legLines.withIndex()) {
        for (i in 0 until line.size - 1) {
            val d = Geo.distanceToSegmentM(tap, line[i], line[i + 1]).distanceM
            if (d <= legM) {
                legM = d
                leg = index
            }
        }
    }
    return if (leg >= 0) SketchHit.Leg(leg) else SketchHit.Map
}
