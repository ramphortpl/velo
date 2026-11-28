package fr.velogo.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import fr.velogo.app.R

/**
 * Barlow Condensed (licence OFL) : une police étroite et très lisible, inspirée de la signalisation routière.
 * Elle ne sert qu'aux **chiffres** (vitesse, distance, durée…) : ils doivent se lire d'un coup d'œil sur un guidon.
 * Tout le texte, titres compris, est dans la police du téléphone.
 */
val BarlowCondensed = FontFamily(
    Font(R.font.barlow_condensed_medium, FontWeight.Medium),
    Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
)

private val base = Typography()

val VeloGoTypography = Typography(
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

/** Le grand titre d'un onglet (« Mes sorties », « Réglages »…), quand la liste est en haut. */
val ScreenTitleStyle = TextStyle(
    fontWeight = FontWeight.Bold,
    fontSize = 28.sp,
    lineHeight = 34.sp,
    letterSpacing = 0.sp,
)

/**
 * Style des chiffres : chiffres « tabulaires » (tous de même largeur) pour que l'affichage ne tremble pas
 * quand la vitesse change, et interligne serré pour occuper toute la hauteur disponible.
 */
val NumberStyle = TextStyle(
    fontFamily = BarlowCondensed,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
    letterSpacing = 0.sp,
    lineHeight = 1.em,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)

/** Petites étiquettes au-dessus des chiffres (« Vitesse », « Distance »…) : discrètes, dans la police du téléphone. */
val LabelCapsStyle = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 12.sp,
    letterSpacing = 0.02.em,
)
