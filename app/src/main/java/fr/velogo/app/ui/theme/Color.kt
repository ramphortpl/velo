package fr.velogo.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Les trois couleurs du logo (`docs/logo`), les seules couleurs de marque de l'appli.
 * Vert foncé pour l'action principale et ce qui est choisi, vert vif pour ce qui est en marche, rose pour la trace
 * et pour arrêter. Tout le reste est gris neutre.
 */
object Brand {
    val Deep = Color(0xFF014A38)
    val Fresh = Color(0xFF01CD95)
    val Pink = Color(0xFFE70180)
}

/**
 * Thème clair : des gris neutres, sans teinte, et du blanc. `surface` est le fond des écrans (un gris très clair),
 * `surfaceContainerLow` celui des cartes et des feuilles (blanc), `surfaceContainerHighest` ce qui est en creux.
 *
 * La couleur est rare, pour qu'elle veuille dire quelque chose : le vert foncé du logo pour l'action principale et
 * ce qui est choisi, son vert vif pour ce qui est en marche, son rose pour la trace et pour arrêter.
 */
val LightColors: ColorScheme = lightColorScheme(
    primary = Brand.Deep,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE4EEEA),
    onPrimaryContainer = Color(0xFF013527),
    secondary = Color(0xFF00795C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFECEEF1),
    onSecondaryContainer = Color(0xFF1A1F23),
    tertiary = Color(0xFFC8006E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFCE4EF),
    onTertiaryContainer = Color(0xFF3E0020),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF4F5F7),
    onBackground = Color(0xFF14181B),
    surface = Color(0xFFF4F5F7),
    onSurface = Color(0xFF14181B),
    surfaceVariant = Color(0xFFE7E9EC),
    onSurfaceVariant = Color(0xFF59626A),
    outline = Color(0xFF7C858D),
    outlineVariant = Color(0xFFDDE0E4),
    inverseSurface = Color(0xFF23282C),
    inverseOnSurface = Color(0xFFF1F3F5),
    inversePrimary = Color(0xFF4FE0B6),
    // Material teinte certaines surfaces avec cette couleur : un gris, pour que rien ne verdisse.
    surfaceTint = Color(0xFF59626A),
    surfaceDim = Color(0xFFDCDFE3),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFAFAFB),
    surfaceContainerHigh = Color(0xFFF2F3F5),
    surfaceContainerHighest = Color(0xFFE9EBEE),
)

/** Thème sombre : un gris anthracite neutre, des cartes un ton au-dessus, et le vert vif du logo pour l'action. */
val DarkColors: ColorScheme = darkColorScheme(
    primary = Brand.Fresh,
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF12332B),
    onPrimaryContainer = Color(0xFFA6F5DB),
    secondary = Color(0xFF8FD6BD),
    onSecondary = Color(0xFF00382A),
    secondaryContainer = Color(0xFF242A2F),
    onSecondaryContainer = Color(0xFFE6E9EC),
    tertiary = Color(0xFFFF6CB5),
    onTertiary = Color(0xFF5E0034),
    tertiaryContainer = Color(0xFF4A1230),
    onTertiaryContainer = Color(0xFFFFD9E7),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F1215),
    onBackground = Color(0xFFE8EBEE),
    surface = Color(0xFF0F1215),
    onSurface = Color(0xFFE8EBEE),
    surfaceVariant = Color(0xFF2A3036),
    onSurfaceVariant = Color(0xFFA9B1B8),
    outline = Color(0xFF7B848C),
    outlineVariant = Color(0xFF2A3036),
    inverseSurface = Color(0xFFE8EBEE),
    inverseOnSurface = Color(0xFF23282C),
    inversePrimary = Brand.Deep,
    surfaceTint = Color(0xFFA9B1B8),
    surfaceDim = Color(0xFF0F1215),
    surfaceBright = Color(0xFF32393F),
    surfaceContainerLowest = Color(0xFF0A0C0E),
    surfaceContainerLow = Color(0xFF181C20),
    surfaceContainer = Color(0xFF1B2024),
    surfaceContainerHigh = Color(0xFF20262B),
    surfaceContainerHighest = Color(0xFF2A3036),
)

/**
 * Thème « plein soleil » : noir pur sur blanc pur, sans gris.
 * Sur un écran LCD peu lumineux, c'est ce qui reste lisible sur le guidon en plein été.
 */
val SunlightColors: ColorScheme = LightColors.copy(
    primary = Color(0xFF004D3C),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFFFFFFF),
    onSurfaceVariant = Color(0xFF000000),
    outline = Color(0xFF000000),
    outlineVariant = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF2F2F2),
    surfaceContainerHighest = Color(0xFFE8E8E8),
)

/** Couleurs propres au vélo, en plus de celles de Material. */
data class RideColors(
    /** La trace enregistrée sur la carte : le rose du logo. */
    val track: Color,
    /** L'itinéraire à suivre : bleu, la seule couleur qui tranche sur tous les fonds de carte. */
    val route: Color,
    val climb: Color,
    val descent: Color,
    /** Bouton d'arrêt. */
    val stop: Color,
    val onStop: Color,
    /** Pause en cours, signal moyen : ce qui demande un peu d'attention. */
    val paused: Color,
    /** La pluie, et le fond des messages qui l'annoncent. */
    val rain: Color,
    val rainContainer: Color,
    val onRainContainer: Color,
    /** Le soleil. */
    val sun: Color,
    /** Ce qui est en marche (carte qui suit la position, bon signal) : le vert vif du logo, lisible sur fond clair. */
    val active: Color,
)

val LightRideColors = RideColors(
    track = Brand.Pink,
    route = Color(0xFF1565C0),
    climb = Color(0xFFD1006F),
    descent = Color(0xFF00795C),
    stop = Brand.Pink,
    onStop = Color(0xFFFFFFFF),
    paused = Color(0xFF8A5A00),
    rain = Color(0xFF1A66C9),
    rainContainer = Color(0xFFD9E8FF),
    onRainContainer = Color(0xFF062B5C),
    sun = Color(0xFFC27A00),
    active = Color(0xFF00A57B),
)

val DarkRideColors = RideColors(
    track = Color(0xFFFF4FA3),
    route = Color(0xFF64B5F6),
    climb = Color(0xFFFF6CB5),
    descent = Color(0xFF4FE0B6),
    stop = Color(0xFFFF4FA3),
    onStop = Color(0xFF3E0020),
    paused = Color(0xFFF5BF48),
    rain = Color(0xFF8CBBFF),
    rainContainer = Color(0xFF123A6B),
    onRainContainer = Color(0xFFD9E8FF),
    sun = Color(0xFFF5BF48),
    active = Brand.Fresh,
)
