package fr.velogo.app.nav

import android.app.Application
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import fr.velogo.app.AppContainer
import fr.velogo.app.offline.OfflineStore
import fr.velogo.app.ui.nav.plannerFigures
import fr.velogo.core.geo.Geo
import fr.velogo.core.geo.LatLon
import fr.velogo.core.nav.BikeType
import fr.velogo.core.nav.Maneuver
import fr.velogo.core.nav.Route
import fr.velogo.core.nav.RoutePreference
import fr.velogo.routing.PlanFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import java.io.File

/**
 * Le tracé d'un itinéraire au doigt, de bout en bout, avec le vrai moteur d'itinéraire et de vraies données : le
 * morceau de Corse des essais du module `routing` (Corte), installé comme le serait une carte hors ligne.
 *
 * On pose des points comme le fait l'écran quand on touche la carte, et on regarde ce que le panneau recevra : le
 * tracé tronçon par tronçon, puis l'itinéraire entier, prêt à être suivi.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlannerRoutingTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var container: AppContainer
    private val navigation get() = container.navigation
    private val state get() = navigation.planner.value

    // Corte : la gare, la citadelle, le centre, l'entrée de la vallée de la Restonica.
    private val gare = LatLon(42.3003, 9.1576)
    private val citadelle = LatLon(42.3056, 9.1492)
    private val centre = LatLon(42.3060, 9.1500)
    private val restonica = LatLon(42.2890, 9.1200)

    @Before
    fun installRoutingData() {
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        for (root in app.getExternalFilesDirs(null)) if (root != null) ShadowEnvironment.setExternalStorageState(root, Environment.MEDIA_MOUNTED)
        container = AppContainer(app)
        val store = container.offline.store
        val directory = checkNotNull(store.directory(0)) { "pas de dossier pour les cartes hors ligne" }
        val source = File("../routing/src/test/resources/dalles/dalle-E9_N42.rd5")
        val installed = source.copyTo(File(directory, source.name), overwrite = true)
        // Un fichier n'est tenu pour installé qu'avec sa notice (taille vérifiée).
        File(directory, source.name + OfflineStore.NOTICE).writeText("""{"sha256":"essai","taille":${installed.length()}}""")
        store.reload()
        assertTrue("les données d'itinéraire de Corte ne sont pas vues comme installées", navigation.hasRoutingData)

        navigation.openPlanner()
        await("le panneau d'itinéraire s'ouvre") { state.open }
        // Les réglages survivent d'un essai à l'autre (c'est leur rôle) : chaque essai repart du choix de départ.
        navigation.setPreference(RoutePreference.SAFE)
        navigation.setBike(BikeType.HYBRID)
    }

    private fun await(what: String, timeoutMs: Long = 60_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("toujours pas après $timeoutMs ms : $what ; état : $state")
            Thread.sleep(20)
        }
    }

    /** Attend l'itinéraire prêt à être suivi ; [previous] : celui d'avant, qui ne compte pas. */
    private fun awaitRoute(previous: Route? = null): Route {
        await("un itinéraire prêt") {
            check(state.error == null) { "le calcul a échoué : ${state.error}" }
            val route = state.selectedOption?.route
            route != null && route !== previous && !state.busy
        }
        return state.selectedOption!!.route
    }

    @Test
    fun `deux points poses donnent un trace puis un itineraire pret a suivre`() {
        navigation.addPoint(gare, "Gare de Corte")
        assertNull("un seul point : rien à tracer", state.draft)
        assertFalse(state.isReady)

        navigation.addPoint(citadelle, "Citadelle")
        // Le tracé existe aussitôt (tout droit tant que son tronçon n'est pas calculé) ; l'itinéraire suit.
        assertNotNull(state.draft)
        val route = awaitRoute()

        // De la gare à la citadelle : un peu plus de deux kilomètres, en montée.
        assertTrue("distance ${route.distanceM}", route.distanceM in 1_700.0..3_400.0)
        assertTrue("départ à ${Geo.distanceM(route.points.first(), gare)} m de la gare", Geo.distanceM(route.points.first(), gare) < 60)
        assertTrue(Geo.distanceM(route.points.last(), citadelle) < 60)
        assertTrue("dénivelé ${route.ascentM}", route.ascentM in 40.0..160.0)
        // Il porte ses consignes : c'est lui qu'on suivra.
        assertEquals(Maneuver.ARRIVE, route.instructions.last().maneuver)
        assertTrue("consignes : ${route.instructions.size}", route.instructions.size >= 3)
        assertEquals(listOf(gare, citadelle), route.waypoints)
        assertEquals(listOf(RoutePreference.SAFE), state.selectedOption!!.preferences)

        // Le tracé dessiné pendant le calcul annonçait la même chose, à très peu près.
        val draft = state.draft!!
        assertTrue(draft.complete)
        assertEquals(1, draft.legs.size)
        assertEquals(route.distanceM, draft.distanceM, route.distanceM * 0.02 + 40.0)
        assertTrue("le tracé suit les routes : ${draft.line.size} points", draft.line.size > 20)
        // Ce que le panneau écrit vient de l'itinéraire prêt.
        val figures = plannerFigures(state)!!
        assertTrue(figures.distance, figures.distance.endsWith(" km"))
        assertTrue(figures.duration, figures.duration.endsWith(" min"))
    }

    @Test
    fun `deplacer un point boucler et annuler refont l itineraire`() {
        navigation.addPoint(gare, "Gare de Corte")
        navigation.addPoint(citadelle, "Citadelle")
        val first = awaitRoute()

        // Le point d'arrivée, déplacé vers la vallée de la Restonica : l'itinéraire s'allonge et finit là-bas.
        navigation.movePoint(1, restonica)
        val moved = awaitRoute(first)
        // Le point touché est au fond de la vallée, à l'écart de la route : l'itinéraire s'arrête au plus près.
        assertTrue("arrivée à ${Geo.distanceM(moved.points.last(), restonica)} m du point posé", Geo.distanceM(moved.points.last(), restonica) < 450)
        assertTrue("${moved.distanceM} contre ${first.distanceM}", moved.distanceM > first.distanceM)

        // Un point de passage au milieu : on touche le tracé, puis le centre-ville.
        navigation.insertPoint(0, centre)
        val via = awaitRoute(moved)
        assertEquals(listOf(gare, centre, restonica), via.waypoints)
        assertEquals(2, state.draft!!.legs.size)
        assertTrue("l'itinéraire passe à ${via.distanceTo(centre)} m du centre", via.distanceTo(centre) < 150)

        // Boucle : après le dernier point, retour à la gare.
        navigation.setLoop(true)
        val loop = awaitRoute(via)
        assertTrue(state.loop)
        assertEquals(3, state.draft!!.legs.size)
        assertTrue("retour à ${Geo.distanceM(loop.points.last(), gare)} m de la gare", Geo.distanceM(loop.points.last(), gare) < 80)
        assertTrue(loop.distanceM > via.distanceM)

        // Annuler : la boucle redevient un aller simple, le même qu'avant.
        navigation.undo()
        val undone = awaitRoute(loop)
        assertFalse(state.loop)
        assertEquals(via.distanceM, undone.distanceM, 1.0)
        // Rétablir, puis l'autre sens : la boucle garde son départ.
        navigation.redo()
        val again = awaitRoute(undone)
        assertEquals(loop.distanceM, again.distanceM, 1.0)
        navigation.reverse()
        val reversed = awaitRoute(again)
        assertEquals(listOf(gare, restonica, centre, gare), reversed.waypoints)
    }

    @Test
    fun `changer de preference refait l itineraire et l appli retient le choix`() {
        navigation.addPoint(centre, "Centre")
        navigation.addPoint(restonica, "Restonica")
        val safe = awaitRoute()
        navigation.setPreference(RoutePreference.FAST)
        val fast = awaitRoute(safe)
        assertEquals(listOf(RoutePreference.FAST), state.selectedOption!!.preferences)
        assertTrue("le plus rapide n'est pas plus long à parcourir : ${fast.durationS} contre ${safe.durationS}", fast.durationS <= safe.durationS * 1.02)

        // À la prochaine ouverture, la préférence est celle de la dernière fois.
        val later = AppContainer(app).navigation
        later.openPlanner()
        await("la préférence retenue est relue") { later.planner.value.open && later.planner.value.preference == RoutePreference.FAST }
    }

    @Test
    fun `un point hors des cartes du telephone le dit et annuler rend l itineraire`() {
        navigation.addPoint(gare, "Gare de Corte")
        navigation.addPoint(citadelle, "Citadelle")
        val route = awaitRoute()

        // Bastia : la carte de cette zone n'est pas dans les données de l'essai.
        navigation.addPoint(LatLon(42.70, 9.45))
        await("l'échec est annoncé") { state.error != null }
        assertEquals(RouteService.message(PlanFailure.MISSING_DATA), state.error)
        assertTrue(state.needsData)
        assertFalse(state.isReady)
        // Le tracé garde ce qui est calculé : le premier tronçon reste dessiné, le second est tout droit.
        assertEquals(2, state.draft!!.legs.size)
        assertFalse(state.draft!!.complete)

        navigation.undo()
        val back = awaitRoute()
        assertNull(state.error)
        assertEquals(route.distanceM, back.distanceM, 1.0)
    }

    @Test
    fun `l itineraire trace se suit et fermer le panneau garde le trace`() {
        navigation.addPoint(gare, "Gare de Corte")
        navigation.addPoint(citadelle, "Citadelle")
        val route = awaitRoute()

        navigation.closePlanner()
        assertFalse(state.open)
        assertEquals(2, state.points.size)
        navigation.openPlanner()
        await("le panneau se rouvre sur le même tracé") { state.open }
        assertTrue(state.isReady)
        assertTrue(state.canUndo)

        navigation.startGuidance()
        val guidance = navigation.guidance.value
        assertNotNull(guidance)
        assertTrue(guidance!!.route === route)
        assertEquals("Citadelle", guidance.destination)
        assertFalse(guidance.followOnly)
        assertFalse(state.open)
        navigation.stopGuidance()
        assertNull(navigation.guidance.value)
    }
}
