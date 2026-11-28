package fr.velogo.app.nav

import fr.velogo.app.map.groundMeters
import fr.velogo.app.ui.nav.plannerFigures
import fr.velogo.app.ui.nav.plannerHint
import fr.velogo.app.ui.nav.pointName
import fr.velogo.app.map.PlanMarker
import fr.velogo.app.ui.ride.sketchMarkers
import fr.velogo.core.geo.Geo
import fr.velogo.core.geo.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le tracé qu'on dessine au doigt, sans carte ni calcul : ses points, ses tronçons, son historique, et ce qu'un
 * appui sur la carte y désigne.
 */
class RouteSketchTest {

    private val corte = LatLon(42.3094, 9.1490)
    private fun at(northM: Double, eastM: Double = 0.0): LatLon {
        val north = Geo.offset(corte.lat, corte.lon, 0.0, northM)
        return Geo.offset(north.lat, north.lon, 90.0, eastM)
    }

    private val a = PlanPoint(at(0.0), "A")
    private val b = PlanPoint(at(1_000.0), "B")
    private val c = PlanPoint(at(1_000.0, 1_000.0), "C")

    @Test
    fun `les troncons relient les points dans l ordre`() {
        assertTrue(Sketch().legs.isEmpty())
        assertTrue(Sketch(listOf(a)).legs.isEmpty())
        assertFalse(Sketch(listOf(a)).isRoutable)

        val open = Sketch(listOf(a, b, c))
        assertEquals(listOf(a.position to b.position, b.position to c.position), open.legs)
        assertEquals(listOf(a.position, b.position, c.position), open.waypoints)

        // Une boucle ajoute le tronçon du retour, et le départ redevient l'arrivée.
        val loop = open.withLoop(true)
        assertEquals(c.position to a.position, loop.legs.last())
        assertEquals(3, loop.legs.size)
        assertEquals(listOf(a.position, b.position, c.position, a.position), loop.waypoints)
    }

    @Test
    fun `inserer sur un troncon fait passer l itineraire par un point de plus`() {
        val loop = Sketch(listOf(a, b), loop = true)
        // Sur le tronçon de l'aller : entre A et B.
        assertEquals(listOf("A", "C", "B"), loop.insert(0, c).points.map { it.label })
        // Sur le tronçon du retour : après B, avant de revenir à A.
        assertEquals(listOf("A", "B", "C"), loop.insert(1, c).points.map { it.label })
        // Un tronçon qui n'existe pas : rien ne change.
        assertEquals(loop, loop.insert(5, c))
    }

    @Test
    fun `le trace a une taille limite`() {
        var sketch = Sketch()
        repeat(Sketch.MAX_POINTS + 5) { sketch = sketch.add(PlanPoint(at(it * 100.0), "P$it")) }
        assertEquals(Sketch.MAX_POINTS, sketch.points.size)
    }

    @Test
    fun `l historique annule et retablit`() {
        val history = SketchHistory()
        assertFalse(history.canUndo)
        assertFalse(history.undo())

        assertTrue(history.apply(Sketch(listOf(a))))
        assertTrue(history.apply(Sketch(listOf(a, b))))
        // Le même tracé, encore : rien à empiler.
        assertFalse(history.apply(Sketch(listOf(a, b))))

        assertTrue(history.undo())
        assertEquals(listOf(a), history.current.points)
        assertTrue(history.canRedo)
        assertTrue(history.redo())
        assertEquals(listOf(a, b), history.current.points)
        assertFalse(history.redo())

        history.undo()
        history.apply(Sketch(listOf(a, c)))
        assertFalse("un nouveau geste efface ce qui pouvait être rétabli", history.canRedo)

        history.reset()
        assertFalse(history.canUndo)
        assertTrue(history.current.points.isEmpty())
    }

    @Test
    fun `un point renomme l est aussi dans l historique`() {
        val history = SketchHistory()
        val unnamed = PlanPoint(b.position, NavigationController.MAP_POINT)
        history.apply(Sketch(listOf(a, unnamed)))
        history.apply(Sketch(listOf(a, unnamed, c)))
        history.amend { it.renamed(b.position, NavigationController.MAP_POINT, "Rue de la Gare") }
        assertEquals("Rue de la Gare", history.current.points[1].label)
        // Renommer n'est pas un geste à annuler ; et le tracé d'avant porte le nom lui aussi.
        history.undo()
        assertEquals(listOf("A", "Rue de la Gare"), history.current.points.map { it.label })
        history.undo()
        assertTrue(history.current.points.isEmpty())
    }

    @Test
    fun `un appui designe un point le trace ou la carte`() {
        val points = listOf(a.position, b.position, c.position)
        // Deux tronçons, tracés comme ils le seraient par le calcul : quelques points chacun.
        val legs = listOf(
            (0..10).map { at(it * 100.0) },
            (0..10).map { at(1_000.0, it * 100.0) },
        )
        // À 8 m du point B, avec un doigt de 20 m : c'est le point, pas le tracé qui y passe.
        assertEquals(SketchHit.Point(1), sketchHit(points, legs, at(1_000.0, 8.0), 20.0))
        // Au milieu du premier tronçon, 12 m à côté : le tracé.
        assertEquals(SketchHit.Leg(0), sketchHit(points, legs, at(500.0, 12.0), 20.0))
        assertEquals(SketchHit.Leg(1), sketchHit(points, legs, at(1_012.0, 600.0), 20.0))
        // À 60 m de tout : la carte, donc un nouveau point.
        assertEquals(SketchHit.Map, sketchHit(points, legs, at(500.0, 60.0), 20.0))
        // La même distance, carte vue de plus loin (un doigt y couvre 100 m) : c'est le tracé.
        assertEquals(SketchHit.Leg(0), sketchHit(points, legs, at(500.0, 60.0), 100.0))
        // Entre deux points proches, le plus proche l'emporte.
        assertEquals(SketchHit.Point(0), sketchHit(listOf(at(0.0), at(30.0)), emptyList(), at(10.0), 25.0))
        assertEquals(SketchHit.Point(1), sketchHit(listOf(at(0.0), at(30.0)), emptyList(), at(22.0), 25.0))
        // Rien de posé : tout appui pose le premier point.
        assertEquals(SketchHit.Map, sketchHit(emptyList(), emptyList(), corte, 50.0))
    }

    @Test
    fun `la largeur d un doigt en metres depend du zoom et de la latitude`() {
        // Au zoom 15, à l'équateur : 40 075 km / (512 × 2^15) = 2,39 m par dp.
        assertEquals(2.389, groundMeters(1.0, 0.0, 15.0), 0.001)
        // Un zoom de moins : le double. À Corte (42,3° N), moins qu'à l'équateur.
        assertEquals(2 * groundMeters(22.0, 42.3, 15.0), groundMeters(22.0, 42.3, 14.0), 1e-9)
        assertEquals(22 * 2.389 * Math.cos(Math.toRadians(42.3)), groundMeters(22.0, 42.3, 15.0), 0.02)
    }

    @Test
    fun `les reperes du trace sur la carte`() {
        val three = listOf(a.position, b.position, c.position)
        assertEquals(
            listOf(PlanMarker.Kind.START, PlanMarker.Kind.VIA, PlanMarker.Kind.END),
            sketchMarkers(three, loop = false).map { it.kind },
        )
        assertEquals(1, sketchMarkers(three, loop = false)[1].number)
        // Une boucle n'a pas d'autre arrivée que son départ : ses autres points sont des étapes, numérotées.
        val loop = sketchMarkers(three, loop = true)
        assertEquals(listOf(PlanMarker.Kind.START, PlanMarker.Kind.VIA, PlanMarker.Kind.VIA), loop.map { it.kind })
        assertEquals(listOf(1, 2), loop.drop(1).map { it.number })
        assertEquals(listOf(PlanMarker.Kind.START), sketchMarkers(listOf(a.position), loop = false).map { it.kind })
    }

    @Test
    fun `ce que le panneau dit du trace`() {
        assertEquals("Touche la carte pour placer le départ.", plannerHint(PlannerState(open = true)))
        assertEquals("Touche la carte pour tracer l'itinéraire.", plannerHint(PlannerState(open = true, points = listOf(a))))
        assertNull(plannerHint(PlannerState(open = true, points = listOf(a, b))))
        assertNull(plannerFigures(PlannerState(open = true, points = listOf(a))))

        // Tant que l'itinéraire entier n'est pas prêt, les chiffres sont ceux des tronçons déjà calculés.
        val drafting = PlannerState(
            open = true, points = listOf(a, b, c),
            draft = RouteDraft(listOf(listOf(a.position, b.position), listOf(b.position, c.position)), 12_400.0, 180.0, 42 * 60.0, complete = true),
        )
        val figures = plannerFigures(drafting)!!
        assertEquals("12,4 km", figures.distance)
        assertEquals("180 m", figures.ascent)

        val state = PlannerState(open = true, points = listOf(a, PlanPoint(b.position, NavigationController.MAP_POINT), c))
        assertEquals("Départ · A", pointName(state, 0))
        assertEquals("Étape 1", pointName(state, 1))
        assertEquals("Arrivée · C", pointName(state, 2))
        // En boucle, le dernier point posé n'est pas l'arrivée : c'est une étape de plus.
        assertEquals("Étape 2 · C", pointName(state.copy(loop = true), 2))
    }
}
