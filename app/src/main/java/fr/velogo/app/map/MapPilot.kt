package fr.velogo.app.map

import android.location.Location
import fr.velogo.app.recording.LiveTrack
import fr.velogo.core.geo.BoundingBox
import fr.velogo.core.geo.LatLon

/** Le moteur qui dessine un fond de carte. */
enum class MapEngine {
    /** MapLibre : le plan de VeloGo, CyclOSM, l'IGN et la carte hors ligne. */
    MAPLIBRE,

    /** Le kit de Mapbox : ses conditions n'admettent ses cartes que dans son propre moteur. */
    MAPBOX,
}

/**
 * Où regarde une carte : sert à passer d'un moteur à l'autre sans changer de vue. [center] est le point montré au
 * milieu de ce que laissent les marges [padding] : une carte cadrée au-dessus du panneau d'itinéraire a une marge
 * en bas, et sans elle la même vue se retrouverait décalée sous le panneau (vu sur l'émulateur, fabrication n° 39).
 */
data class MapCamera(val center: LatLon, val zoom: Double, val bearingDeg: Double = 0.0, val padding: MapPadding = MapPadding.NONE)

/** Marges d'une carte, en pixels : la place de ce qui la recouvre sur chaque bord. */
data class MapPadding(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    companion object {
        val NONE = MapPadding(0.0, 0.0, 0.0, 0.0)
    }
}

/**
 * Ce que l'écran « Rouler » demande à sa carte, quel que soit le moteur qui la dessine : ce qu'il faut y tracer,
 * où est la position, comment la suivre.
 */
interface MapPilot {
    /** Vrai tant que la carte suit la position ; passe à faux dès qu'on la déplace au doigt. */
    val isFollowing: Boolean

    /** Appelé quand on appuie longuement sur la carte (pour y placer un point d'itinéraire). */
    var onLongPress: ((LatLon) -> Unit)?

    /** Appelé quand on commence à déplacer la carte au doigt. */
    var onUserMove: (() -> Unit)?

    /**
     * Appelé quand on touche la carte : l'endroit touché, et ce que la largeur d'un doigt y mesure sur le terrain,
     * en mètres (voir [groundMeters]). C'est ainsi qu'on trace un itinéraire : un appui, un point.
     */
    var onTap: ((LatLon, Double) -> Unit)?

    /** Carte masquée par un autre panneau : son rendu s'arrête, sans la détruire. */
    fun setVisible(isVisible: Boolean)

    /** Trace de la sortie en cours. */
    fun setLiveTrack(track: LiveTrack)

    /** Itinéraires proposés : celui de rang [selected] est mis en avant, les autres restent en retrait. */
    fun setRoutes(options: List<List<LatLon>>, selected: Int)

    /** Guidage : l'itinéraire affiché est parcouru jusqu'à [position], sur son segment de rang [segment]. */
    fun setRouteProgress(segment: Int, position: LatLon)

    fun clearRouteProgress()

    /** Guidage : le tracé de la prochaine manœuvre, dessiné en flèche ; une liste vide l'efface. */
    fun setManeuverArrow(points: List<LatLon>)

    /** Départ, étapes et arrivée d'un itinéraire en préparation. */
    fun setPlanMarkers(markers: List<PlanMarker>)

    /** Centre de la carte affichée, ou null si elle n'est pas prête. */
    fun center(): LatLon?

    /** Nouvelle position : déplace le repère et, si le suivi est actif, la carte. */
    fun updateLocation(newLocation: Location)

    /** Recentre la carte sur la position et reprend le suivi. */
    fun follow()

    /** Carte orientée dans le sens de la marche (vrai) ou nord en haut (faux), hors guidage. */
    fun setHeadingUp(enabled: Boolean)

    /** Vue de guidage (dans le sens de la marche, inclinée, rapprochée) ou vue ordinaire. */
    fun setNavigation(enabled: Boolean)

    /** Ce qui recouvre la carte en haut et en bas pendant le guidage, en pixels. */
    fun setNavigationInsets(topPx: Int, bottomPx: Int)

    /** Cadre la carte sur une emprise, vue de dessus et nord en haut, dans la place que laissent les marges. */
    fun fit(box: BoundingBox, paddingPx: Int, topPx: Int = paddingPx, bottomPx: Int = paddingPx, endPx: Int = paddingPx, animate: Boolean = false)

    /**
     * Le cap de la carte, en degrés : 0 quand le nord est en haut, 90 quand c'est l'est. C'est un état de Compose :
     * l'écran y lit de quoi tourner sa boussole, qu'il dessine et place lui-même. Celles des moteurs de carte sont
     * coupées : elles se posaient en haut à droite, sous la pastille météo, où on ne les voyait pas.
     */
    val bearingDeg: Float

    /**
     * Remet le nord en haut, sans changer d'endroit ni de zoom, et quitte l'orientation « dans le sens de la marche »
     * si elle était choisie (comme [setHeadingUp] à faux). Sans effet en vue de guidage.
     *
     * C'est un seul ordre donné à la carte, et il doit le rester : chez MapLibre, deux mises en suivi lancées coup
     * sur coup s'annulent (l'annonce « mouvement annulé » de la première arrive après le début de la seconde, qui se
     * croit alors terminée, et la position suivante l'interrompt). Vu à la fabrication n° 46 : un appui sur la
     * boussole changeait le réglage puis remettait le nord, et la carte restait tournée.
     */
    fun resetNorth()

    /**
     * Où poser, en bas à gauche de la carte, les mentions que le moteur affiche lui-même (logo et bouton
     * d'information de Mapbox) : à [startPx] du bord et à [bottomPx] du bas, là où l'écran pose la mention des
     * autres fonds. Sans effet pour un moteur qui n'affiche rien de lui-même.
     */
    fun setOrnamentInsets(startPx: Int, bottomPx: Int)
}

/** Demi-largeur d'un doigt posé sur la carte, en dp : ce qu'on touche à moins de cela est considéré comme touché. */
const val TAP_REACH_DP = 22.0

/**
 * Ce que mesure sur le terrain, en mètres, un écart de [dp] à l'écran, à la latitude [latDeg] et au zoom [zoom].
 * Les deux moteurs de carte comptent le zoom de la même façon : au zoom 0, le monde tient dans un carré de 512 dp.
 */
fun groundMeters(dp: Double, latDeg: Double, zoom: Double): Double =
    dp * 40_075_016.686 * kotlin.math.cos(Math.toRadians(latDeg)) / (512.0 * Math.pow(2.0, zoom))
