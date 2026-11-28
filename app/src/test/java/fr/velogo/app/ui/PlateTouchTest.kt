package fr.velogo.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import fr.velogo.app.ui.components.GlassControlStack
import fr.velogo.app.ui.components.Segmented
import fr.velogo.app.ui.components.StackControl
import fr.velogo.app.ui.ride.RideMode
import fr.velogo.app.ui.theme.GlassBox
import fr.velogo.app.ui.theme.ThemeMode
import fr.velogo.app.ui.theme.VeloGoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Ce qui est posé sur la carte est plein au toucher : un appui sur un panneau, sur le vide entre deux boutons ou sur
 * la barre d'onglets ne doit jamais atteindre la carte, dessous, où il poserait un point d'itinéraire qu'on ne
 * verrait pas.
 *
 * La carte est remplacée ici par un fond qui compte les appuis reçus : pour Compose, la vraie carte est comme lui un
 * élément placé sous l'habillage, qui reçoit tout ce que rien n'arrête au-dessus.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi")
class PlateTouchTest {
    @get:Rule
    val compose = createComposeRule()

    /** Les appuis qui ont atteint le fond, sous l'habillage. */
    private var reached = 0

    private fun over(content: @Composable () -> Unit) {
        compose.setContent {
            VeloGoTheme(mode = ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().testTag("carte").clickable { reached++ })
                    Box(Modifier.align(Alignment.Center)) { content() }
                }
            }
        }
    }

    @Test
    fun `le fond recoit bien ce que rien n arrete`() {
        // Le témoin : un simple dessin, sans réaction propre, laisse passer l'appui. C'est ce qui arrivait aux panneaux.
        over { Box(Modifier.size(200.dp, 120.dp).background(Color.White).testTag("dessin")) }
        compose.onNodeWithTag("dessin").performClick()
        assertEquals(1, reached)
    }

    @Test
    fun `un appui sur une plaque ne la traverse pas`() {
        over {
            GlassBox(Modifier.size(240.dp, 140.dp).testTag("plaque")) { Text("12,4 km") }
        }
        compose.onNodeWithTag("plaque").performClick()
        compose.onNodeWithText("12,4 km").performClick()
        assertEquals(0, reached)
        // À côté de la plaque, la carte reçoit toujours ses appuis.
        compose.onNodeWithTag("carte").performClick()
        compose.onNodeWithTag("plaque").performClick()
        assertEquals(0, reached)
    }

    @Test
    fun `un bouton grise dans une plaque ne laisse pas passer l appui`() {
        var undone = 0
        over {
            GlassBox(Modifier.testTag("plaque")) {
                Box(Modifier.size(46.dp).testTag("annuler").clickable(enabled = false) { undone++ })
            }
        }
        compose.onNodeWithTag("annuler").performClick()
        assertEquals(0, undone)
        assertEquals(0, reached)
    }

    @Test
    fun `les boutons poses dans une plaque repondent toujours`() {
        var layers = 0
        over {
            GlassControlStack(controls = listOf(StackControl(fr.velogo.app.R.drawable.ic_layers, "Changer de fond de carte", onClick = { layers++ })), activeColor = Color.Green)
        }
        compose.onNodeWithTag("carte").assertExists()
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Changer de fond de carte")).performClick()
        assertEquals(1, layers)
        assertEquals(0, reached)
    }

    @Test
    fun `le selecteur pose sur la carte arrete l appui jusque dans sa marge`() {
        var mode = RideMode.MAP
        over {
            Box(Modifier.padding(0.dp).testTag("sélecteur")) {
                Segmented(
                    options = listOf(RideMode.MAP to "Carte", RideMode.DATA to "Données"),
                    selected = mode,
                    onSelect = { mode = it },
                    floating = true,
                )
            }
        }
        compose.onNodeWithText("Données").performClick()
        assertEquals(RideMode.DATA, mode)
        assertEquals(0, reached)
    }
}
