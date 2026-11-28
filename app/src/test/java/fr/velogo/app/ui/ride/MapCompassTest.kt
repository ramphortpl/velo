package fr.velogo.app.ui.ride

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import fr.velogo.app.map.MapLayers
import fr.velogo.app.nav.GuidanceState
import fr.velogo.app.ui.theme.ThemeMode
import fr.velogo.app.ui.weather.WeatherGlance
import fr.velogo.app.ui.weather.weatherGlance
import fr.velogo.core.geo.Geo
import fr.velogo.core.nav.BikeType
import fr.velogo.core.nav.Instruction
import fr.velogo.core.nav.Maneuver
import fr.velogo.core.nav.NavState
import fr.velogo.core.nav.Route
import fr.velogo.core.nav.RoutePreference
import fr.velogo.core.ride.RideSnapshot
import fr.velogo.core.ride.RideState
import fr.velogo.core.ride.RideTotals
import fr.velogo.core.weather.WeatherPoint
import fr.velogo.core.weather.WeatherReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * La boussole de la carte. Celle des moteurs de carte se posait en haut à droite, sous la barre du haut : c'est là
 * que se range la pastille météo, qui la cachait (signalé par l'auteur le 28/11/2026, sur son téléphone). L'écran
 * dessine donc la sienne et la place lui-même : on vérifie ici qu'elle se montre quand il faut, que rien ne la
 * recouvre, et ce que fait un appui.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi")
class MapCompassTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = 1_795_000_000_000L

    private fun glance(): WeatherGlance {
        val hour = 3_600_000L
        val first = now - now % hour
        val hours = (0 until 6).map { h ->
            WeatherPoint(timeMs = first + h * hour, temperatureC = 12.0, apparentC = 10.0, precipitationMm = 0.0, code = 2, windKmh = 14.0, windFromDeg = 280.0, gustKmh = 22.0)
        }
        return weatherGlance(WeatherReport(45.9, 6.13, fetchedAtMs = now, current = hours.first(), hourly = hours, quarters = emptyList()), now, null)!!
    }

    private fun guidance(): GuidanceState {
        val points = (0..40).map { Geo.offset(45.9, 6.13, 20.0, it * 100.0) }
        val distances = Route.cumulativeDistances(points)
        val route = Route(
            points = points, elevations = null, distances = distances, durationS = 900.0, ascentM = 40.0, descentM = 10.0,
            instructions = listOf(Instruction(20, distances[20], Maneuver.LEFT), Instruction(40, distances[40], Maneuver.ARRIVE)),
            waypoints = listOf(points.first(), points.last()),
        )
        val nav = NavState(
            progressM = 500.0, remainingM = 3_500.0, remainingS = 700.0, offsetM = 2.0, isOffRoute = false,
            next = route.instructions[0], distanceToNextM = 1_500.0, then = route.instructions[1], arrived = false,
        )
        return GuidanceState(route, nav, BikeType.HYBRID, RoutePreference.SAFE, "Arrivée")
    }

    /** L'habillage de la carte, avec la météo affichée. [turned] : le cap de la carte ; [northUps] compte les appuis. */
    private fun show(
        turned: Float,
        guiding: Boolean = false,
        headingUp: Boolean = false,
        recording: Boolean = false,
        northUps: IntArray = IntArray(1),
    ) {
        val snapshot = if (recording) {
            RideSnapshot(state = RideState.RECORDING, startTimeMs = now - 600_000, totals = RideTotals(distanceM = 3_200.0, movingMs = 580_000, elapsedMs = 600_000), speedMps = 6.5)
        } else RideSnapshot()
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                RideChrome(
                    snapshot = snapshot, mode = RideMode.MAP, onMode = {}, themeMode = ThemeMode.LIGHT, sunlight = false,
                    attribution = MapLayers.OPENFREEMAP.attribution, following = true, headingUp = headingUp,
                    hasLocationPermission = true, gps = GpsChipModel(GpsTone.GOOD, "GPS ±4 m"),
                    topInset = 28.dp, bottomPadding = 59.dp, snackbar = SnackbarHostState(),
                    onLayers = {}, onRecenter = {}, onToggleHeading = {}, onRequestPermission = {},
                    onStart = {}, onPause = {}, onResume = {}, onStop = {}, onStopHint = {},
                    guidance = if (guiding) guidance() else null,
                    weather = glance(),
                    compass = MapCompass(bearing = { turned }, onNorthUp = if (guiding) null else ({ northUps[0]++ })),
                )
            }
        }
    }

    private fun bounds(description: String, substring: Boolean = false): DpRect =
        compose.onNodeWithContentDescription(description, substring = substring).getBoundsInRoot()

    private fun DpRect.overlaps(other: DpRect): Boolean =
        Rect(left.value, top.value, right.value, bottom.value).overlaps(Rect(other.left.value, other.top.value, other.right.value, other.bottom.value))

    @Test
    fun `la carte au nord n affiche pas de boussole`() {
        show(turned = 0f)
        compose.onAllNodesWithContentDescription("Boussole").assertCountEquals(0)
    }

    @Test
    fun `la carte tournee montre la boussole sous la meteo et un appui remet le nord en haut`() {
        val northUps = IntArray(1)
        show(turned = 40f, northUps = northUps)
        val compass = bounds("Boussole")
        val weather = bounds("Météo", substring = true)
        assertFalse("la boussole est sous la pastille météo : $compass contre $weather", compass.overlaps(weather))
        assertTrue("la boussole se range sous la météo", compass.top >= weather.bottom)

        compose.onNodeWithContentDescription("Boussole").performClick()
        assertEquals(1, northUps[0])
    }

    @Test
    fun `dans le sens de la marche la boussole reste affichee meme cap au nord`() {
        // Sinon elle clignoterait à chaque fois que la route passe au nord.
        show(turned = 0f, headingUp = true)
        compose.onAllNodesWithContentDescription("Boussole").assertCountEquals(1)
    }

    @Test
    fun `en guidage la boussole se range sous le bandeau le rappel des donnees et la meteo`() {
        val northUps = IntArray(1)
        show(turned = 300f, guiding = true, recording = true, northUps = northUps)
        val compass = bounds("Boussole")
        val weather = bounds("Météo", substring = true)
        val banner = bounds("Guidage :", substring = true)
        assertFalse(compass.overlaps(weather))
        assertFalse(compass.overlaps(banner))
        assertTrue(weather.top >= banner.bottom)
        assertTrue(compass.top >= weather.bottom)

        // En guidage, la carte suit le sens de la marche : la boussole montre le nord, elle ne commande rien.
        compose.onNodeWithContentDescription("Boussole").performClick()
        assertEquals(0, northUps[0])
    }

    @Test
    fun `une carte a peine tournee compte pour une carte au nord`() {
        assertFalse(isTurned(0f))
        assertFalse(isTurned(1f))
        assertFalse(isTurned(359.2f))
        assertFalse(isTurned(-0.8f))
        assertFalse(isTurned(720.5f))
        assertTrue(isTurned(2f))
        assertTrue(isTurned(358f))
        assertTrue(isTurned(-90f))
        assertTrue(isTurned(180f))
    }
}
