package fr.velogo.app.nav

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import fr.velogo.app.AppContainer
import fr.velogo.app.ui.nav.StartReturnText
import fr.velogo.app.ui.nav.startReturnText
import fr.velogo.core.geo.Geo
import fr.velogo.core.geo.LatLon
import fr.velogo.core.nav.BikeType
import fr.velogo.core.nav.RoutePreference
import fr.velogo.core.nav.Instruction
import fr.velogo.core.nav.Maneuver
import fr.velogo.core.nav.Route
import fr.velogo.core.nav.RouteShape
import fr.velogo.core.nav.StartReturn
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tracer un itinéraire point par point, le boucler, et arrêter au départ un trajet qui y repasse puis continue.
 *
 * Ici, pas de données d'itinéraire : les tronçons ne se calculent pas. Ce qu'on vérifie, c'est le tracé lui-même
 * (les points, leur ordre, la boucle, annuler et rétablir), qui change aussitôt, avant tout calcul.
 *
 * Origine de la boucle (22/11/2026) : un trajet annoncé 40,1 km pour une sortie de 31 km. L'arrivée était restée à
 * Bouffémont et le retour à la maison avait été ajouté comme simple étape : l'itinéraire faisait la boucle,
 * repassait par la maison puis repartait vers Bouffémont par les routes du début, invisibles sur la carte sous le
 * premier passage.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlannerSketchTest {
    private val navigation = AppContainer(ApplicationProvider.getApplicationContext<Application>()).navigation
    private val state get() = navigation.planner.value
    private val labels get() = state.points.map { it.label }

    private val home = LatLon(48.997, 2.218)
    private val chauvry = LatLon(49.0497, 2.2674)
    private val andilly = LatLon(49.0046, 2.3025)
    private val bouffemont = LatLon(49.0395, 2.2925)

    @Test
    fun `chaque point pose s ajoute au bout du trace et tout s annule`() {
        assertTrue(state.points.isEmpty())
        assertFalse(state.canUndo)

        navigation.addPoint(home, "Maison")
        navigation.addPoint(chauvry, "Chauvry")
        navigation.addPoint(bouffemont, "Bouffémont")
        assertEquals(listOf("Maison", "Chauvry", "Bouffémont"), labels)
        assertTrue(state.canUndo)
        assertFalse(state.canRedo)

        navigation.undo()
        assertEquals(listOf("Maison", "Chauvry"), labels)
        assertTrue(state.canRedo)
        navigation.redo()
        assertEquals(listOf("Maison", "Chauvry", "Bouffémont"), labels)

        // Un nouveau point après une annulation : ce qu'on avait annulé ne se rétablit plus.
        navigation.undo()
        navigation.addPoint(andilly, "Andilly")
        assertEquals(listOf("Maison", "Chauvry", "Andilly"), labels)
        assertFalse(state.canRedo)

        navigation.clearPlan()
        assertTrue(state.points.isEmpty())
        // Tout effacer s'annule comme le reste.
        navigation.undo()
        assertEquals(listOf("Maison", "Chauvry", "Andilly"), labels)
    }

    @Test
    fun `un point se deplace se retire et s insere au milieu du trace`() {
        navigation.addPoint(home, "Maison")
        navigation.addPoint(bouffemont, "Bouffémont")

        // On touche le tracé entre la maison et Bouffémont, puis Chauvry : l'itinéraire y passera.
        navigation.insertPoint(0, chauvry)
        assertEquals(listOf(home, chauvry, bouffemont), state.points.map { it.position })

        navigation.movePoint(1, andilly)
        assertEquals(listOf(home, andilly, bouffemont), state.points.map { it.position })

        navigation.removePoint(1)
        assertEquals(listOf("Maison", "Bouffémont"), labels)
        // Un rang qui n'existe pas ne change rien, et ne s'empile pas dans l'historique.
        navigation.removePoint(7)
        navigation.undo()
        assertEquals(listOf(home, andilly, bouffemont), state.points.map { it.position })
    }

    @Test
    fun `au dela du nombre de points permis l ecran le dit au lieu d ignorer l appui`() {
        repeat(Sketch.MAX_POINTS) { navigation.addPoint(Geo.offset(home.lat, home.lon, 90.0, 150.0 * it), "P$it") }
        assertEquals(Sketch.MAX_POINTS, state.points.size)
        // Sans données d'itinéraire, le calcul des tronçons échoue vite : on le laisse le dire avant de continuer.
        val deadline = System.currentTimeMillis() + 5_000
        while (state.error == null && System.currentTimeMillis() < deadline) Thread.sleep(20)

        navigation.addPoint(chauvry, "De trop")
        assertEquals(Sketch.MAX_POINTS, state.points.size)
        assertEquals(NavigationController.TOO_MANY_POINTS, state.error)
        navigation.insertPoint(0, andilly)
        assertEquals(Sketch.MAX_POINTS, state.points.size)

        // Un point retiré, et il y a de nouveau de la place.
        navigation.removePoint(1)
        navigation.addPoint(chauvry, "Chauvry")
        assertEquals(Sketch.MAX_POINTS, state.points.size)
        assertEquals("Chauvry", labels.last())
    }

    @Test
    fun `aller ici repart d une carte vierge et l ancien trace revient en annulant`() {
        navigation.addPoint(home, "Maison")
        navigation.addPoint(chauvry, "Chauvry")

        // Appui long sur la carte, panneau fermé : un nouvel itinéraire, pas un point de plus au bout de l'ancien.
        // Ici le téléphone n'a pas de position (l'appli l'attend quelques secondes) : le point touché reste seul.
        navigation.goTo(andilly, "Andilly", fresh = true)
        val deadline = System.currentTimeMillis() + 20_000
        while (labels != listOf("Andilly") && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertEquals(listOf("Andilly"), labels)
        assertTrue(state.open)

        navigation.undo()
        assertEquals(listOf("Maison", "Chauvry"), labels)
    }

    @Test
    fun `un lieu cherche s ajoute au bout du trace`() {
        navigation.addPoint(home, "Maison")
        navigation.goTo(bouffemont, "Bouffémont")
        val deadline = System.currentTimeMillis() + 5_000
        while (labels.size < 2 && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(listOf("Maison", "Bouffémont"), labels)
    }

    @Test
    fun `une boucle revient au depart et il lui faut au moins deux points`() {
        navigation.addPoint(home, "Maison")
        navigation.setLoop(true)
        assertFalse("avec le seul départ, il n'y a rien à boucler", state.loop)

        navigation.addPoint(chauvry, "Chauvry")
        navigation.setLoop(true)
        assertTrue(state.loop)

        // Un point de plus : la boucle reviendra au départ après lui.
        navigation.addPoint(bouffemont, "Bouffémont")
        assertTrue(state.loop)
        assertEquals(listOf("Maison", "Chauvry", "Bouffémont"), labels)

        navigation.removePoint(2)
        navigation.removePoint(1)
        assertFalse("un seul point restant : plus de boucle", state.loop)
    }

    @Test
    fun `l autre sens garde le depart d une boucle et retourne un aller simple`() {
        navigation.addPoint(home, "Maison")
        navigation.addPoint(chauvry, "Chauvry")
        navigation.addPoint(bouffemont, "Bouffémont")
        navigation.addPoint(andilly, "Andilly")

        navigation.reverse()
        assertEquals(listOf("Andilly", "Bouffémont", "Chauvry", "Maison"), labels)
        navigation.reverse()

        navigation.setLoop(true)
        navigation.reverse()
        assertEquals(listOf("Maison", "Andilly", "Bouffémont", "Chauvry"), labels)
        assertTrue(state.loop)
    }

    @Test
    fun `changer de velo ou de preference garde le trace`() {
        navigation.addPoint(home, "Maison")
        navigation.addPoint(chauvry, "Chauvry")
        navigation.setBike(BikeType.ROAD)
        navigation.setPreference(RoutePreference.FLAT)
        assertEquals(BikeType.ROAD, state.bike)
        assertEquals(RoutePreference.FLAT, state.preference)
        assertEquals(listOf("Maison", "Chauvry"), labels)
        // Ce ne sont pas des modifications du tracé : « Annuler » retire toujours le dernier point.
        navigation.undo()
        assertEquals(listOf("Maison"), labels)
        assertEquals(BikeType.ROAD, state.bike)
    }

    /** Un carré de 2 km de côté autour de la maison, puis de nouveau le premier côté sur [tailM] mètres. */
    private fun loopThenTail(tailM: Int): Route {
        val points = ArrayList<LatLon>()
        points.add(home)
        fun go(bearing: Double, meters: Int) = repeat(meters / 50) { points.add(Geo.offset(points.last().lat, points.last().lon, bearing, 50.0)) }
        go(0.0, 2_000); go(90.0, 2_000); go(180.0, 2_000); go(270.0, 2_000); go(0.0, tailM)
        val distances = Route.cumulativeDistances(points)
        return Route(
            points = points, elevations = null, distances = distances, durationS = distances.last() / 5.0, ascentM = 200.0, descentM = 200.0,
            instructions = listOf(Instruction(40, distances[40], Maneuver.RIGHT), Instruction(points.size - 1, distances.last(), Maneuver.ARRIVE)),
            waypoints = listOf(home, points[40], home, points.last()),
        )
    }

    @Test
    fun `un trajet enregistre qui repasse par son depart s arrete a ce retour`() {
        val saved = loopThenTail(3_000)
        runBlocking { navigation.showSaved("Entraînement 1", saved, BikeType.HYBRID, savedId = 12) }
        assertEquals(12L, state.savedId)
        assertEquals(11_000.0, state.selectedOption!!.route.distanceM, 30.0)
        assertNotNull(RouteShape.returnToStart(state.selectedOption!!.route))

        val shortened = navigation.stopAtStart()

        assertNotNull(shortened)
        assertEquals(8_000.0, shortened!!.distanceM, 30.0)
        // Le trajet affiché est le trajet raccourci, toujours sous son nom et rattaché à son enregistrement.
        assertEquals(shortened, state.selectedOption!!.route)
        assertEquals("Entraînement 1", state.importedName)
        assertEquals(12L, state.savedId)
        assertTrue(state.open)
        assertNull(RouteShape.returnToStart(shortened))
        // Une seconde demande n'a plus rien à couper.
        assertNull(navigation.stopAtStart())
        assertEquals(shortened, state.selectedOption!!.route)
    }

    @Test
    fun `un trajet qui ne repasse pas par son depart n est pas touche`() {
        val loop = loopThenTail(0)
        runBlocking { navigation.showSaved("Boucle", loop, BikeType.ROAD, savedId = 3) }
        assertNull(navigation.stopAtStart())
        assertEquals(loop, state.selectedOption!!.route)
    }

    @Test
    fun `terminer la sortie arrete aussi le guidage`() {
        runBlocking { navigation.showSaved("Entraînement 1", loopThenTail(3_000), BikeType.HYBRID, savedId = 12) }
        navigation.startGuidance()
        assertNotNull(navigation.guidance.value)

        // Ce que l'enregistreur annonce quand une sortie se termine, qu'elle soit enregistrée ou trop courte.
        val rideEnds = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val link = navigation.endWith(rideEnds)
        val deadline = System.currentTimeMillis() + 5_000
        while (rideEnds.subscriptionCount.value == 0 && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertNotNull("tant que la sortie dure, le guidage aussi", navigation.guidance.value)

        rideEnds.tryEmit(Unit)
        while (navigation.guidance.value != null && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertNull("le bandeau et le tracé restaient affichés après « Terminer »", navigation.guidance.value)
        // Le trajet, lui, n'est pas perdu : le bouton « Itinéraire » le rouvre.
        assertTrue(state.isReady)
        link.cancel()
    }

    @Test
    fun `arreter le guidage ne le laisse pas revenir`() {
        runBlocking { navigation.showSaved("Entraînement 1", loopThenTail(3_000), BikeType.HYBRID, savedId = 12) }
        // Démarré puis arrêté de nombreuses fois, depuis un autre fil que celui du suivi : l'arrêt doit toujours
        // l'emporter (une mise à jour du suivi en cours ne doit pas remettre le guidage en place).
        repeat(50) {
            navigation.startGuidance()
            assertNotNull(navigation.guidance.value)
            navigation.stopGuidance()
            assertNull(navigation.guidance.value)
        }
        Thread.sleep(200)
        assertNull(navigation.guidance.value)
    }

    @Test
    fun `preparer autre chose detache le trajet enregistre`() {
        runBlocking { navigation.showSaved("Entraînement 1", loopThenTail(3_000), BikeType.HYBRID, savedId = 12) }
        navigation.addPoint(bouffemont, "Bouffémont")
        assertNull(state.savedId)
        assertNull(state.importedName)
        assertTrue(state.options.isEmpty())
    }

    @Test
    fun `ce que le panneau dit d un trajet qui repasse par son depart`() {
        val back = StartReturn(index = 900, distanceM = 29_300.0, remainingM = 10_800.0)
        assertEquals(
            StartReturnText("Repasse par le départ après 29,3 km, puis continue 10,8 km.", "Arrêter au départ"),
            startReturnText(back, compact = true),
        )
        val full = startReturnText(back, compact = false)
        assertEquals("Arrêter au départ (29,3 km)", full.button)
        assertTrue(full.message, full.message.startsWith("Cet itinéraire revient à son point de départ après 29,3 km, puis continue encore 10,8 km jusqu'à l'arrivée."))
        assertTrue(full.message, full.message.contains("les deux passages se superposent"))
    }
}
