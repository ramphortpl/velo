package fr.velogo.app.ui.nav

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.velogo.app.R
import fr.velogo.app.nav.PlannerState
import fr.velogo.app.ui.components.AccentButton
import fr.velogo.app.ui.components.ChartSeries
import fr.velogo.app.ui.components.OutlinedButton
import fr.velogo.app.ui.components.ProfileChart
import fr.velogo.app.ui.theme.Corners
import fr.velogo.app.ui.theme.GlassBox
import fr.velogo.app.ui.theme.LocalGlass
import fr.velogo.app.ui.theme.LocalRideColors
import fr.velogo.app.ui.theme.NumberStyle
import fr.velogo.core.format.Formats
import fr.velogo.core.nav.BikeType
import fr.velogo.core.nav.Maneuver
import fr.velogo.core.nav.Route
import fr.velogo.core.nav.RoutePreference
import fr.velogo.core.nav.RouteShape
import fr.velogo.core.nav.StartReturn
import fr.velogo.core.nav.WayMix

/** Ce que le panneau d'itinéraire peut demander. */
interface PlannerActions {
    fun close()
    fun setBike(bike: BikeType)
    fun setPreference(preference: RoutePreference)
    /** Ouvre la recherche d'un lieu : il devient le point suivant du tracé. */
    fun search()
    /** Pose sa propre position comme point du tracé (le départ, le plus souvent). */
    fun useMyPosition()
    fun undo()
    fun redo()
    /** Boucle : l'itinéraire revient au point de départ. */
    fun setLoop(enabled: Boolean)
    fun reverse()
    /** Efface tout le tracé. */
    fun clear()
    /** L'itinéraire repasse par son départ puis continue : l'arrêter à ce retour. */
    fun stopAtStart()
    fun startGuidance()
    fun toggleVoice()
    fun save()
    /** Ouvre le partage de l'itinéraire : affiche à envoyer, ou fichier GPX. */
    fun share()
    fun importGpx()
    fun openSaved()
    fun openOfflineMaps()
    /** Ouvre le détail de la météo du trajet. */
    fun openWeather()
    /** Le point qu'on vient de toucher : le prochain appui sur la carte le déplacera. */
    fun movePoint(index: Int)
    fun removePoint(index: Int)
    /** Ne rien faire du point ou du tracé qu'on vient de toucher. */
    fun dismissPrompt()
}

/** Ce que le tracé attend, quand le prochain appui sur la carte n'est pas simplement « un point de plus ». */
sealed interface SketchPrompt {
    /** Un point posé vient d'être touché : le déplacer ou le retirer. */
    data class PointChosen(val index: Int) : SketchPrompt

    /** Le prochain appui sur la carte déplace ce point. */
    data class Moving(val index: Int) : SketchPrompt

    /** Le tracé vient d'être touché sur ce tronçon : le prochain appui y fait passer l'itinéraire. */
    data class Bending(val leg: Int) : SketchPrompt
}

/** Ce que le panneau dit de la météo le long de l'itinéraire. */
data class PlannerWeather(
    /** « 11 à 14° · vent de face 15 km/h · pluie vers 15:30 (km 24) », ou l'état de la recherche. */
    val text: String,
    /** De la pluie est prévue sur le trajet. */
    val wet: Boolean = false,
)

/** Les trois chiffres d'un itinéraire, tels que le panneau les écrit ; null tant qu'il n'y a rien à mesurer. */
data class PlannerFigures(val distance: String, val duration: String, val ascent: String)

/**
 * Les chiffres à afficher : ceux de l'itinéraire prêt, sinon ceux du tracé en cours (tronçons déjà calculés).
 * Fonction pure, vérifiée par les tests.
 */
fun plannerFigures(state: PlannerState): PlannerFigures? {
    val route = state.selectedOption?.route
    val (distanceM, durationS, ascentM) = when {
        route != null -> Triple(route.distanceM, route.durationS, route.ascentM)
        state.draft != null && state.draft.distanceM > 0.0 -> Triple(state.draft.distanceM, state.draft.durationS, state.draft.ascentM)
        else -> return null
    }
    return PlannerFigures(Formats.distanceAuto(distanceM), Formats.durationWords((durationS * 1000).toLong()), "${Formats.meters(ascentM)} m")
}

/** La consigne affichée tant que le tracé n'a pas de quoi être mesuré, ou null. Fonction pure. */
fun plannerHint(state: PlannerState): String? = when {
    state.isImported -> null
    state.points.isEmpty() -> "Touche la carte pour placer le départ."
    state.points.size == 1 -> "Touche la carte pour tracer l'itinéraire."
    else -> null
}

/**
 * Le panneau d'itinéraire, posé en bas de la carte. On trace en touchant la carte, qui reste visible et utilisable
 * au-dessus : chaque appui ajoute un point, relié au précédent en suivant les routes. Le panneau dit où on en est
 * (distance, durée, dénivelé), laisse annuler, choisir son vélo et ce qu'on privilégie, boucler, puis enregistrer
 * ou partir.
 *
 * Un itinéraire prêt se déplie ([expanded]) pour montrer son profil, la nature des voies et la météo : avec sa
 * poignée, en la tirant ou en la touchant, ou avec le bouton « Détails ».
 */
@Composable
fun PlannerPanel(
    state: PlannerState,
    hasRoutingData: Boolean,
    voiceEnabled: Boolean,
    actions: PlannerActions,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    /** Météo du trajet ; null si la météo est désactivée. */
    weather: PlannerWeather? = null,
    expanded: Boolean = false,
    onExpandedChange: (Boolean) -> Unit = {},
    /** Ce que le tracé attend du prochain appui sur la carte, s'il attend quelque chose de particulier. */
    prompt: SketchPrompt? = null,
    /** L'itinéraire affiché vient d'être enregistré tel quel : inutile de proposer de l'enregistrer encore. */
    saved: Boolean = false,
) {
    // Une feuille posée sur la barre d'onglets, sur toute la largeur. Ses coins du bas, arrondis comme ceux du haut,
    // descendent derrière la barre (pleine, et dessinée par-dessus) : on ne voit que le haut arrondi, et plus de bande
    // de carte entre le panneau et la barre. La hauteur annoncée est celle qu'on voit.
    val under = Corners.Panel
    GlassBox(
        modifier = modifier.fillMaxWidth().layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, (placeable.height - under.roundToPx()).coerceAtLeast(0)) { placeable.place(0, 0) }
        },
        style = LocalGlass.current.panel,
        corner = Corners.Panel,
        contentAlignment = Alignment.TopStart,
    ) {
        // Les boutons du bas restent toujours visibles ; le reste défile au-dessus s'il manque de place.
        Column(
            Modifier
                .clip(RoundedCornerShape(Corners.Panel))
                .animateContentSize(tween(180))
                .heightIn(max = maxHeight + under)
                .padding(bottom = 12.dp + under)
        ) {
            PanelHeader(state, voiceEnabled, expanded, onExpandedChange, actions)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (prompt != null && !state.isImported) PromptBar(state, prompt, actions) else Summary(state, expanded, onExpandedChange, actions)
                if (!state.isImported) Tools(state, actions)
                Notices(state, hasRoutingData, expanded, actions)
                if (expanded && state.isReady) Details(state, weather, actions)
            }
            Footer(state, saved, actions)
        }
    }
}

// --- Haut du panneau ------------------------------------------------------------------------------------------

/**
 * La poignée, puis le titre et ses boutons. Quand un itinéraire est prêt, toute cette zone se tire vers le haut
 * pour déplier le panneau, vers le bas pour le replier ; un appui sur la poignée fait la même chose.
 */
@Composable
private fun PanelHeader(state: PlannerState, voiceEnabled: Boolean, expanded: Boolean, onExpandedChange: (Boolean) -> Unit, actions: PlannerActions) {
    val change by rememberUpdatedState(onExpandedChange)
    val isExpanded by rememberUpdatedState(expanded)
    val threshold = with(LocalDensity.current) { 28.dp.toPx() }
    var dragged by remember { mutableFloatStateOf(0f) }
    val drag = rememberDraggableState { delta -> dragged += delta }
    Column(
        Modifier.draggable(
            state = drag,
            enabled = state.isReady,
            orientation = Orientation.Vertical,
            onDragStarted = { dragged = 0f },
            onDragStopped = { velocity ->
                when {
                    dragged < -threshold || velocity < -900f -> change(true)
                    dragged > threshold || velocity > 900f -> change(false)
                }
            },
        )
    ) {
        if (state.isReady) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .clickable(onClickLabel = if (expanded) "Replier pour voir la carte en grand" else "Déplier le détail") { change(!isExpanded) }
                    .semantics { contentDescription = if (expanded) "Replier le panneau" else "Déplier le panneau" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
            }
        } else {
            Spacer(Modifier.height(6.dp))
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                state.importedName ?: "Nouvel itinéraire",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!state.isImported) {
                IconButton(onClick = actions::search) { Icon(painterResource(R.drawable.ic_search), contentDescription = "Chercher un lieu") }
            }
            PanelMenu(state, voiceEnabled, actions)
            IconButton(onClick = actions::close) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Fermer l'itinéraire") }
        }
    }
}

/** Le menu du panneau : ce dont on se sert plus rarement. */
@Composable
private fun PanelMenu(state: PlannerState, voiceEnabled: Boolean, actions: PlannerActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Plus d'options") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun item(label: String, icon: Int, enabled: Boolean = true, onClick: () -> Unit) = DropdownMenuItem(
                text = { Text(label) },
                leadingIcon = { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp)) },
                enabled = enabled,
                onClick = {
                    open = false
                    onClick()
                },
            )
            if (!state.isImported) {
                item("Partir de ma position", R.drawable.ic_my_location, enabled = state.points.isEmpty(), onClick = actions::useMyPosition)
                item("Inverser le sens", R.drawable.ic_swap_vert, enabled = state.points.size >= 2, onClick = actions::reverse)
                item("Tout effacer", R.drawable.ic_delete, enabled = state.points.isNotEmpty(), onClick = actions::clear)
                HorizontalDivider()
            }
            item("Partager l'itinéraire", R.drawable.ic_share, enabled = state.isReady, onClick = actions::share)
            item(
                if (voiceEnabled) "Couper le guidage vocal" else "Activer le guidage vocal",
                if (voiceEnabled) R.drawable.ic_volume_up else R.drawable.ic_volume_off,
                onClick = actions::toggleVoice,
            )
            HorizontalDivider()
            item("Mes trajets", R.drawable.ic_bookmark, onClick = actions::openSaved)
            item("Importer un fichier GPX", R.drawable.ic_upload_file, onClick = actions::importGpx)
        }
    }
}

// --- Où en est le tracé ---------------------------------------------------------------------------------------

/** Les chiffres de l'itinéraire, ou la consigne tant qu'il n'y a rien à mesurer. */
@Composable
private fun Summary(state: PlannerState, expanded: Boolean, onExpandedChange: (Boolean) -> Unit, actions: PlannerActions) {
    val figures = plannerFigures(state)
    val hint = plannerHint(state)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        if (figures != null) {
            Row(
                Modifier.weight(1f).semantics(mergeDescendants = true) {
                    contentDescription = "${figures.distance}, ${figures.duration}, ${figures.ascent} de dénivelé"
                },
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(figures.distance, style = NumberStyle.copy(fontSize = 30.sp), color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                Spacer(Modifier.width(12.dp))
                Text(
                    "${figures.duration} · ↗ ${figures.ascent}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
            if (state.isReady) {
                TextButton(onClick = { onExpandedChange(!expanded) }) {
                    Text(if (expanded) "Voir la carte" else "Détails", maxLines = 1)
                    Spacer(Modifier.width(2.dp))
                    Icon(painterResource(if (expanded) R.drawable.ic_expand_more else R.drawable.ic_expand_less), contentDescription = null, modifier = Modifier.size(20.dp))
                }
            }
        } else if (hint != null) {
            Text(hint, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
            if (state.points.isEmpty()) TextButton(onClick = actions::useMyPosition) { Text("Partir de ma position", maxLines = 1) }
        }
    }
}

/** Ce qu'on peut faire du point ou du tracé qu'on vient de toucher. */
@Composable
private fun PromptBar(state: PlannerState, prompt: SketchPrompt, actions: PlannerActions) {
    Surface(
        shape = RoundedCornerShape(Corners.Inner),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            when (prompt) {
                is SketchPrompt.PointChosen -> {
                    Text(
                        pointName(state, prompt.index),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { actions.movePoint(prompt.index) }) { Text("Déplacer") }
                    TextButton(onClick = { actions.removePoint(prompt.index) }) { Text("Supprimer") }
                }
                is SketchPrompt.Moving -> {
                    Text("Touche l'endroit où le mettre.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = actions::dismissPrompt) { Text("Annuler") }
                }
                is SketchPrompt.Bending -> {
                    Text("Touche l'endroit par où passer.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = actions::dismissPrompt) { Text("Annuler") }
                }
            }
            if (prompt is SketchPrompt.PointChosen) {
                IconButton(onClick = actions::dismissPrompt) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Ne rien changer") }
            }
        }
    }
}

/**
 * « Départ », « Étape 2 », « Arrivée » : le nom d'un point du tracé dans le panneau (le numéro est celui de son
 * repère sur la carte), suivi de son adresse si elle est connue.
 */
fun pointName(state: PlannerState, index: Int): String {
    val role = when {
        index == 0 -> "Départ"
        index == state.points.size - 1 && !state.loop -> "Arrivée"
        else -> "Étape $index"
    }
    val label = state.points.getOrNull(index)?.label
    return if (label == null || label == fr.velogo.app.nav.NavigationController.MAP_POINT) role else "$role · $label"
}

/**
 * Le vélo, ce qu'on privilégie, et la boucle. (Annuler et rétablir sont sur la carte, sous le doigt : voir
 * `SketchUndo` dans l'habillage de la carte.)
 */
@Composable
private fun Tools(state: PlannerState, actions: PlannerActions) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Choice(BIKES, state.bike, "Vélo", actions::setBike)
        Choice(PREFERENCES, state.preference, "Itinéraire", actions::setPreference)
        FilterChip(
            selected = state.loop,
            onClick = { actions.setLoop(!state.loop) },
            enabled = state.points.size >= 2,
            label = { Text("Boucle") },
            leadingIcon = { Icon(painterResource(if (state.loop) R.drawable.ic_check else R.drawable.ic_replay), contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
    }
}

/** Une pastille qui montre le choix en cours et ouvre la liste des autres. */
@Composable
private fun <T> Choice(options: List<Pair<T, String>>, selected: T, what: String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = options.firstOrNull { it.first == selected }?.second.orEmpty()
    Box {
        AssistChip(
            onClick = { open = true },
            label = { Text(label, maxLines = 1) },
            trailingIcon = { Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null, modifier = Modifier.size(18.dp)) },
            modifier = Modifier.semantics { contentDescription = "$what : $label" },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((value, name) in options) {
                DropdownMenuItem(
                    text = { Text(name) },
                    trailingIcon = if (value == selected) ({ Icon(painterResource(R.drawable.ic_check), contentDescription = "Choisi", modifier = Modifier.size(20.dp)) }) else null,
                    onClick = {
                        open = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}

private val BIKES = listOf(BikeType.ROAD to "Vélo de route", BikeType.HYBRID to "VTC · Gravel", BikeType.MTB to "VTT")
private val PREFERENCES = listOf(RoutePreference.SAFE to "Le plus sûr", RoutePreference.FAST to "Le plus rapide", RoutePreference.FLAT to "Peu de dénivelé")

// --- Ce qui ne va pas, ce qu'il faut savoir -------------------------------------------------------------------

@Composable
private fun Notices(state: PlannerState, hasRoutingData: Boolean, expanded: Boolean, actions: PlannerActions) {
    state.error?.let { message ->
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
    if (!state.isImported && (!hasRoutingData || state.needsData)) {
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            shape = RoundedCornerShape(Corners.Inner),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp)) {
                Text(
                    if (hasRoutingData) "Il manque la carte hors ligne de cette zone." else "Pour tracer un itinéraire, il faut la carte hors ligne de la région.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TextButton(onClick = actions::openOfflineMaps, modifier = Modifier.align(Alignment.End)) { Text("Cartes hors ligne", maxLines = 1) }
            }
        }
    }
    StartReturnNotice(state, compact = !expanded, onStop = actions::stopAtStart)
}

// --- Le détail d'un itinéraire prêt ---------------------------------------------------------------------------

@Composable
private fun Details(state: PlannerState, weather: PlannerWeather?, actions: PlannerActions) {
    val selected = state.selectedOption ?: return
    RouteProfile(selected.route, Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 6.dp).height(96.dp))
    selected.route.mix?.let { WayMixBar(it, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) }
    weather?.let { WeatherLine(it, actions::openWeather) }
    if (state.isImported) {
        // Un trajet enregistré garde les consignes de son calcul ; un fichier GPX n'en contient pas.
        val withTurns = selected.route.instructions.any { it.maneuver != Maneuver.ARRIVE }
        Text(
            if (withTurns) "Suivi tel quel, avec ses consignes. Si tu t'en écartes, l'appli te prévient sans le recalculer."
            else "Trace suivie à la ligne, sans consignes de virage.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}

// --- Les boutons du bas ---------------------------------------------------------------------------------------

/** « Enregistrer » (sauf pour un trajet déjà enregistré ; « Enregistré » une fois que c'est fait) et « Démarrer le guidage ». */
@Composable
private fun Footer(state: PlannerState, saved: Boolean, actions: PlannerActions) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.savedId == null) {
            OutlinedButton(onClick = actions::save, enabled = state.isReady && !saved, modifier = Modifier.height(50.dp)) {
                Icon(painterResource(if (saved) R.drawable.ic_check else R.drawable.ic_bookmark_add), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (saved) "Enregistré" else "Enregistrer", maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
        }
        AccentButton(onClick = actions::startGuidance, enabled = state.isReady, modifier = Modifier.weight(1f).height(50.dp)) {
            if (state.busy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                Spacer(Modifier.width(10.dp))
                Text("Calcul…", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            } else {
                Icon(painterResource(R.drawable.ic_navigation_filled), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Démarrer le guidage", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

/**
 * Ce que le panneau dit d'un itinéraire qui repasse par son départ puis continue : la phrase, et le bouton qui
 * l'arrête à ce retour. Fonction pure, vérifiée par les tests.
 */
data class StartReturnText(val message: String, val button: String)

fun startReturnText(back: StartReturn, compact: Boolean): StartReturnText {
    val loop = Formats.distanceAuto(back.distanceM)
    val more = Formats.distanceAuto(back.remainingM)
    return if (compact) {
        StartReturnText("Repasse par le départ après $loop, puis continue $more.", "Arrêter au départ")
    } else {
        StartReturnText(
            "Cet itinéraire revient à son point de départ après $loop, puis continue encore $more jusqu'à l'arrivée. " +
                "Sur la carte, les deux passages se superposent : on n'y voit qu'une boucle.",
            "Arrêter au départ ($loop)",
        )
    }
}

/**
 * Avertit qu'un itinéraire repasse par son départ puis continue : les kilomètres d'après ce retour se
 * superposent au début du tracé et ne se voient pas sur la carte, alors qu'ils comptent dans la distance annoncée.
 */
@Composable
private fun StartReturnNotice(state: PlannerState, compact: Boolean, onStop: () -> Unit) {
    val route = state.selectedOption?.route ?: return
    val back = remember(route) { RouteShape.returnToStart(route) } ?: return
    val text = startReturnText(back, compact)
    Surface(
        shape = RoundedCornerShape(Corners.Inner),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = if (compact) 0.dp else 8.dp, bottom = 8.dp),
    ) {
        if (compact) {
            Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                )
                TextButton(onClick = onStop) { Text(text.button, maxLines = 1) }
            }
        } else {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
                Row {
                    Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(text.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                TextButton(onClick = onStop, modifier = Modifier.align(Alignment.End)) { Text(text.button, maxLines = 1) }
            }
        }
    }
}

/** La météo du trajet en une ligne ; un appui ouvre le détail, endroit par endroit. */
@Composable
private fun WeatherLine(weather: PlannerWeather, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(Corners.Inner),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(if (weather.wet) R.drawable.ic_umbrella else R.drawable.ic_partly_cloudy_day),
                contentDescription = null,
                tint = if (weather.wet) LocalRideColors.current.rain else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Météo sur le trajet", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(weather.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Profil d'altitude d'un itinéraire en fonction de la distance. */
@Composable
private fun RouteProfile(route: Route, modifier: Modifier = Modifier) {
    val elevations = route.elevations ?: return
    val series = remember(route) {
        // Quelques centaines de points suffisent au dessin, même pour un itinéraire de 200 km.
        val step = (route.points.size / 400).coerceAtLeast(1)
        val indices = (route.points.indices step step).toList().let { if (it.last() != route.points.size - 1) it + (route.points.size - 1) else it }
        ChartSeries(FloatArray(indices.size) { (route.distances[indices[it]] / 1000.0).toFloat() }, FloatArray(indices.size) { elevations[indices[it]].toFloat() })
    }
    ProfileChart(
        series = series,
        lineColor = LocalRideColors.current.route,
        modifier = modifier,
        formatX = { Formats.decimal(it.toDouble(), if (route.distanceM < 20_000) 1 else 0) },
    )
}

/** Nature des voies empruntées : une barre proportionnelle et sa légende. */
@Composable
private fun WayMixBar(mix: WayMix, modifier: Modifier = Modifier) {
    val total = mix.totalM
    if (total <= 0.0) return
    val parts = listOf(
        Triple("Pistes cyclables", mix.cyclewayM, CYCLEWAY_COLOR),
        Triple("Petites routes", mix.quietM, QUIET_COLOR),
        Triple("Routes", mix.roadM, ROAD_COLOR),
        Triple("Grands axes", mix.busyM, BUSY_COLOR),
        Triple("Chemins", mix.pathM, PATH_COLOR),
    ).filter { it.second >= total * 0.01 }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))) {
            for ((_, meters, color) in parts) Box(Modifier.weight((meters / total).toFloat()).height(10.dp).background(color))
        }
        Spacer(Modifier.height(6.dp))
        // Deux colonnes de légende au plus par ligne.
        for (line in parts.chunked(2)) {
            Row(Modifier.fillMaxWidth()) {
                for ((label, meters, color) in line) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "$label ${Formats.distanceAuto(meters)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                if (line.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (mix.unpavedM >= total * 0.03) {
            Text(
                "Dont non revêtu : ${Formats.distanceAuto(mix.unpavedM)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val START_COLOR = Color(0xFF12A150)
private val VIA_COLOR = Color(0xFFEF6C00)
private val CYCLEWAY_COLOR = Color(0xFF00875A)
private val QUIET_COLOR = Color(0xFF7CB342)
private val ROAD_COLOR = Color(0xFFF9A825)
private val BUSY_COLOR = Color(0xFFD84315)
private val PATH_COLOR = Color(0xFF8D6E63)
