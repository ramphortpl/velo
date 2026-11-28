package fr.velogo.app.nav

import fr.velogo.app.data.Settings
import fr.velogo.app.data.SettingsRepository
import fr.velogo.app.location.GpsSource
import fr.velogo.app.search.IgnGeocoder
import fr.velogo.app.search.Place
import fr.velogo.core.geo.Geo
import fr.velogo.core.geo.LatLon
import fr.velogo.core.geo.Simplify
import fr.velogo.core.nav.Announcement
import fr.velogo.core.nav.BikeType
import fr.velogo.core.nav.GuidanceAnnouncer
import fr.velogo.core.nav.GuidancePhrases
import fr.velogo.core.nav.Instruction
import fr.velogo.core.nav.Maneuver
import fr.velogo.core.nav.NavState
import fr.velogo.core.nav.Route
import fr.velogo.core.nav.RouteFollower
import fr.velogo.core.nav.RoutePreference
import fr.velogo.core.nav.RouteShape
import fr.velogo.core.nav.RouteSnap
import fr.velogo.core.ride.AscentAccumulator
import fr.velogo.core.ride.TrackPoint
import fr.velogo.routing.PlanFailure
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Le tracé en construction, tel qu'il se dessine pendant qu'on pose des points : un tronçon par paire de points,
 * calculé ou, en attendant, tiré tout droit.
 */
data class RouteDraft(
    /** Le tracé de chaque tronçon, dans l'ordre du parcours. */
    val legs: List<List<LatLon>>,
    /** Distance, dénivelé et durée des tronçons déjà calculés. */
    val distanceM: Double,
    val ascentM: Double,
    val durationS: Double,
    /** Tous les tronçons sont calculés : les chiffres sont ceux du parcours entier. */
    val complete: Boolean,
) {
    /** La ligne à dessiner sur la carte : les tronçons bout à bout. */
    val line: List<LatLon> get() = legs.flatten()
}

/**
 * L'itinéraire qu'on trace ou qu'on s'apprête à suivre.
 *
 * On le construit en posant des points sur la carte ([points], le premier est le départ). Chaque point de plus
 * est relié au précédent par un tronçon qui suit les routes ([draft]) ; dès que le tracé tient debout,
 * l'itinéraire entier est préparé, avec ses consignes ([options], un seul élément). Un trajet enregistré ou une
 * trace importée arrivent tout faits ([importedName]) : rien à tracer.
 */
data class PlannerState(
    val open: Boolean = false,
    val bike: BikeType = BikeType.HYBRID,
    /** Ce que l'itinéraire privilégie : le plus sûr, le plus rapide ou le moins de dénivelé. */
    val preference: RoutePreference = RoutePreference.SAFE,
    val points: List<PlanPoint> = emptyList(),
    /** Boucle : après le dernier point, l'itinéraire revient au départ. */
    val loop: Boolean = false,
    val draft: RouteDraft? = null,
    /** L'itinéraire entier est en cours de préparation (le tracé, lui, est déjà dessiné). */
    val computing: Boolean = false,
    /** L'itinéraire prêt à être suivi : aucun, ou un seul. */
    val options: List<RouteOption> = emptyList(),
    val selected: Int = 0,
    val error: String? = null,
    /** L'échec vient de données d'itinéraire absentes : l'écran propose d'aller les télécharger. */
    val needsData: Boolean = false,
    /** L'itinéraire affiché est une trace importée (GPX) ou un trajet enregistré, et non un tracé. */
    val importedName: String? = null,
    /** Le trajet affiché vient des trajets enregistrés : son identifiant, pour pouvoir y ranger une correction. */
    val savedId: Long? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
) {
    val selectedOption: RouteOption? get() = options.getOrNull(selected)
    val isImported: Boolean get() = importedName != null

    /** Un itinéraire est prêt : on peut le suivre, l'enregistrer, le partager. */
    val isReady: Boolean get() = options.isNotEmpty()

    /** Un calcul est en cours : un tronçon du tracé, ou l'itinéraire entier. */
    val busy: Boolean get() = error == null && (computing || (draft != null && !draft.complete))
}

/** Le guidage en cours. */
data class GuidanceState(
    val route: Route,
    val nav: NavState,
    val bike: BikeType,
    val preference: RoutePreference,
    val destination: String,
    /** Un nouvel itinéraire est en cours de calcul (on s'est écarté du précédent). */
    val rerouting: Boolean = false,
    /** Trace importée : on la suit à la ligne, sans consignes de virage ni recalcul. */
    val followOnly: Boolean = false,
)

/**
 * Chef d'orchestre des itinéraires : préparation, calcul, puis guidage le long de l'itinéraire choisi.
 *
 * Il vit aussi longtemps que l'appli et ne dépend d'aucun écran : on peut préparer ou modifier un itinéraire
 * pendant un enregistrement sans y toucher, et le guidage continue écran éteint tant que l'enregistrement tourne
 * (c'est lui qui maintient l'appli éveillée).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NavigationController(
    private val scope: CoroutineScope,
    private val gps: GpsSource,
    private val routes: RouteService,
    private val geocoder: IgnGeocoder,
    private val settings: SettingsRepository,
    private val voice: VoiceGuide,
) {
    /** Tout ce qui touche au suivi passe par un seul fil d'exécution. */
    private val serial = Dispatchers.Default.limitedParallelism(1)
    private val prefs: StateFlow<Settings> = settings.settings.stateIn(scope, SharingStarted.Eagerly, Settings())

    private val _planner = MutableStateFlow(PlannerState())
    val planner: StateFlow<PlannerState> = _planner

    private val _guidance = MutableStateFlow<GuidanceState?>(null)
    val guidance: StateFlow<GuidanceState?> = _guidance

    /** Le tracé et son historique (annuler, rétablir). Les écrans et les calculs y touchent : tout passe par [lock]. */
    private val lock = Any()
    private val history = SketchHistory()
    /** Les tronçons déjà calculés : déplacer ou retirer un point ne refait que ceux qui changent. */
    private val legs: MutableMap<LegKey, Route> = Collections.synchronizedMap(
        object : LinkedHashMap<LegKey, Route>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LegKey, Route>?): Boolean = size > MAX_LEGS
        }
    )
    private var buildJob: Job? = null
    private var guidanceJob: Job? = null
    /** Lu aussi par l'écran, pour dessiner la position sur l'itinéraire ([snapToRoute]). */
    @Volatile private var follower: RouteFollower? = null
    private var announcer = GuidanceAnnouncer()

    private data class LegKey(val from: LatLon, val to: LatLon, val bike: BikeType, val preference: RoutePreference, val powerW: Int)

    /** Vrai si des données d'itinéraire sont installées. */
    val hasRoutingData: Boolean get() = routes.hasData

    // --- Tracé ------------------------------------------------------------------------------------------------

    /** Ouvre la création d'itinéraire, avec le vélo et la préférence de la dernière fois. */
    fun openPlanner() {
        scope.launch { open() }
    }

    private suspend fun open() {
        val stored = settings.settings.first()
        val bike = BikeType.entries.firstOrNull { it.name == stored.bikeType } ?: BikeType.HYBRID
        val preference = RoutePreference.entries.firstOrNull { it.name == stored.routePreference } ?: RoutePreference.SAFE
        val changed = _planner.value.let { it.bike != bike || it.preference != preference }
        _planner.update { it.copy(open = true, bike = bike, preference = preference) }
        val state = _planner.value
        if (state.isImported) return
        // Un tracé laissé en plan se remet à jour : ses calculs avaient été arrêtés à la fermeture. Si le vélo ou
        // la préférence ont changé entre-temps, l'itinéraire déjà prêt n'est plus le bon : il est refait.
        if (changed) published() else if (!state.isReady) rebuild()
    }

    /**
     * Ferme le panneau. Un tracé en cours est gardé pour y revenir ; un trajet enregistré ou importé, qui n'a
     * rien à modifier, est rangé : le bouton « Itinéraire » rouvre alors une carte vierge.
     */
    fun closePlanner() {
        buildJob?.cancel()
        val (sketch, canUndo, canRedo) = synchronized(lock) { Triple(history.current, history.canUndo, history.canRedo) }
        _planner.update {
            if (it.isImported) PlannerState(bike = it.bike, preference = it.preference, points = sketch.points, loop = sketch.loop, canUndo = canUndo, canRedo = canRedo)
            else it.copy(open = false, computing = false)
        }
    }

    /** Efface le tracé. Comme le reste, cela s'annule. */
    fun clearPlan() = change { Sketch() }

    fun setBike(bike: BikeType) {
        scope.launch { settings.setBikeType(bike.name) }
        if (_planner.value.bike == bike) return
        _planner.update { it.copy(bike = bike) }
        if (!_planner.value.isImported) published()
    }

    fun setPreference(preference: RoutePreference) {
        scope.launch { settings.setRoutePreference(preference.name) }
        if (_planner.value.preference == preference) return
        _planner.update { it.copy(preference = preference) }
        if (!_planner.value.isImported) published()
    }

    /** Un point de plus au bout du tracé : le premier est le départ. */
    fun addPoint(position: LatLon, label: String? = null) {
        if (isFull()) return
        change { it.add(PlanPoint(position, label ?: MAP_POINT)) }
        if (label == null) nameLater(position)
    }

    /** Fait passer l'itinéraire par [position], entre les deux points que relie le tronçon [leg]. */
    fun insertPoint(leg: Int, position: LatLon) {
        if (isFull()) return
        change { it.insert(leg, PlanPoint(position, MAP_POINT)) }
        nameLater(position)
    }

    /** Vrai si le tracé a tous les points qu'il peut avoir ; l'écran le dit alors, plutôt que d'ignorer l'appui. */
    private fun isFull(): Boolean {
        val full = synchronized(lock) { history.current.points.size >= Sketch.MAX_POINTS }
        if (full) _planner.update { it.copy(error = TOO_MANY_POINTS) }
        return full
    }

    fun movePoint(index: Int, position: LatLon) {
        change { it.move(index, PlanPoint(position, MAP_POINT)) }
        nameLater(position)
    }

    fun removePoint(index: Int) = change { it.remove(index) }

    /** Boucle : après le dernier point, l'itinéraire revient à son départ. */
    fun setLoop(enabled: Boolean) = change { it.withLoop(enabled) }

    /** L'autre sens : voir [Sketch.reversed]. */
    fun reverse() = change { it.reversed() }

    fun undo() {
        if (synchronized(lock) { history.undo() }) published()
    }

    fun redo() {
        if (synchronized(lock) { history.redo() }) published()
    }

    /**
     * Ajoute sa propre position au tracé (comme départ, le plus souvent). S'il n'y a pas de position, le dit : on
     * peut toujours toucher la carte.
     */
    fun addMyPosition() {
        scope.launch {
            val here = currentPosition()
            if (here == null) _planner.update { it.copy(error = NO_POSITION) }
            else change { it.add(PlanPoint(here, MY_POSITION)) }
        }
    }

    /**
     * Un endroit choisi d'un seul geste. Adresse trouvée : elle s'ajoute au bout du tracé ; sur une carte vierge,
     * l'itinéraire part de sa propre position. « Aller ici » (appui long sur la carte, panneau fermé, [fresh]) :
     * toujours un nouvel itinéraire depuis sa position, même si un ancien tracé traînait ; il s'annule comme le
     * reste, et l'ancien tracé revient.
     */
    fun goTo(position: LatLon, label: String? = null, fresh: Boolean = false) {
        scope.launch {
            if (!_planner.value.open || _planner.value.isImported) {
                if (_planner.value.isImported) closePlanner()
                open()
            }
            val target = PlanPoint(position, label ?: MAP_POINT)
            val here = if (fresh || synchronized(lock) { history.current.points.isEmpty() }) currentPosition() else null
            change { sketch ->
                // Pendant qu'on cherchait la position, un point a pu être posé au doigt : le lieu s'y ajoute alors.
                if (fresh || sketch.points.isEmpty()) Sketch(listOfNotNull(here?.let { PlanPoint(it, MY_POSITION) }, target))
                else sketch.add(target)
            }
            if (label == null) nameLater(position)
        }
    }

    fun select(index: Int) {
        _planner.update { if (index in it.options.indices) it.copy(selected = index) else it }
    }

    suspend fun search(text: String, near: LatLon?): List<Place> = geocoder.search(text, near)

    /** Propose de suivre une trace importée (GPX) : elle devient l'itinéraire affiché. */
    fun importTrack(name: String?, points: List<TrackPoint>) {
        val route = routeFromTrack(points)
        if (route == null) {
            _planner.update { it.copy(open = true, error = "Ce fichier ne contient pas de trace exploitable.") }
            return
        }
        buildJob?.cancel()
        _planner.update {
            PlannerState(
                open = true, bike = it.bike, preference = it.preference,
                options = listOf(RouteOption(route, emptyList())),
                importedName = name?.takeIf { n -> n.isNotBlank() } ?: "Trace importée",
            )
        }
    }

    /**
     * Reprend un itinéraire enregistré : il redevient l'itinéraire affiché, prêt à être suivi. [savedId] est son
     * identifiant dans les trajets enregistrés.
     */
    suspend fun showSaved(name: String, route: Route, bike: BikeType, savedId: Long? = null) {
        buildJob?.cancel()
        // Un trajet enregistré avant que l'appli ne retienne le nom des rues : on les retrouve d'abord dans la carte
        // du téléphone (une fraction de seconde), sans rien changer d'autre à l'itinéraire. Trop long, ou pas de
        // carte ici : il s'affiche tel quel.
        val turns = route.instructions.filter { it.maneuver != Maneuver.ARRIVE }
        val shown = if (turns.isNotEmpty() && turns.none { it.street != null }) {
            withTimeoutOrNull(NAMING_TIMEOUT_MS) { routes.withStreetNames(route) } ?: route
        } else route
        _planner.update {
            PlannerState(open = true, bike = bike, preference = it.preference, options = listOf(RouteOption(shown, emptyList())), importedName = name, savedId = savedId)
        }
    }

    /**
     * L'itinéraire affiché repasse par son point de départ puis continue (voir [RouteShape.returnToStart]) : on
     * l'arrête à ce retour.
     *
     * Un tracé devient une boucle, avec les points d'avant le retour. Un trajet enregistré ou importé, qui ne se
     * recalcule jamais, est coupé tel quel : la fonction le renvoie alors, pour qu'il puisse être réenregistré.
     */
    fun stopAtStart(): Route? {
        val state = _planner.value
        val option = state.selectedOption ?: return null
        val back = RouteShape.returnToStart(option.route) ?: return null
        if (!state.isImported && state.points.size >= 2) {
            // Les points atteints avant le retour au départ : l'itinéraire y passe dans l'ordre, on les retrouve
            // donc l'un après l'autre le long du tracé. Celui qui ramenait au départ, et les suivants, s'en vont.
            val before = ArrayList<PlanPoint>()
            var cursor = 0
            for (point in state.points.drop(1)) {
                cursor = nearestIndex(option.route, point.position, cursor)
                if (option.route.distances[cursor] >= back.distanceM - RouteShape.NEAR_M) break
                before.add(point)
            }
            if (before.isNotEmpty()) {
                change { Sketch(listOf(state.points.first()) + before, loop = true) }
                return null
            }
        }
        val shortened = option.route.truncatedAt(back.index)
        _planner.update { it.copy(options = listOf(option.copy(route = shortened)), selected = 0) }
        return shortened
    }

    /** Modifie le tracé (la modification s'empile dans l'historique), puis le redessine s'il a changé. */
    private fun change(transform: (Sketch) -> Sketch) {
        val changed = synchronized(lock) { history.apply(transform(history.current)) }
        if (changed) published()
    }

    /** Le tracé a changé (ou le vélo, ou la préférence) : l'écran le montre tout de suite, les calculs suivent. */
    private fun published() {
        val (sketch, canUndo, canRedo) = synchronized(lock) { Triple(history.current, history.canUndo, history.canRedo) }
        _planner.update {
            it.copy(
                points = sketch.points, loop = sketch.loop, canUndo = canUndo, canRedo = canRedo,
                options = emptyList(), selected = 0, computing = false, error = null, needsData = false,
                importedName = null, savedId = null,
            )
        }
        rebuild()
    }

    /**
     * Calcule ce qui manque au tracé : d'abord les tronçons qu'on ne connaît pas encore (les autres sont repris
     * tels quels), dessinés un à un ; puis, une fois le tracé complet et resté tel quel un instant, l'itinéraire
     * entier avec ses consignes. Tout changement du tracé arrête ce qui était en cours.
     */
    private fun rebuild() {
        buildJob?.cancel()
        val sketch = synchronized(lock) { history.current }
        val state = _planner.value
        if (!state.open && !sketch.isRoutable) return
        if (!sketch.isRoutable) {
            _planner.update { it.copy(draft = null, computing = false) }
            return
        }
        val bike = state.bike
        val preference = state.preference
        val power = prefs.value.riderPowerW
        val pairs = sketch.legs
        val known = arrayOfNulls<Route>(pairs.size)
        for (i in pairs.indices) known[i] = legs[LegKey(pairs[i].first, pairs[i].second, bike, preference, power)]

        /** Vrai tant que le tracé affiché est bien celui pour lequel ce calcul a été lancé. */
        fun PlannerState.isCurrent() = this.bike == bike && this.preference == preference && loop == sketch.loop &&
            points.size == sketch.points.size && points.indices.all { points[it].position == sketch.points[it].position }

        _planner.update { if (it.isCurrent()) it.copy(draft = draftOf(pairs, known)) else it }
        buildJob = scope.launch {
            for (i in pairs.indices) {
                if (known[i] != null) continue
                when (val result = routes.leg(pairs[i].first, pairs[i].second, bike, preference, power)) {
                    is RouteResult.Found -> {
                        known[i] = result.route
                        legs[LegKey(pairs[i].first, pairs[i].second, bike, preference, power)] = result.route
                        _planner.update { if (it.isCurrent()) it.copy(draft = draftOf(pairs, known)) else it }
                    }
                    is RouteResult.Failed -> {
                        _planner.update {
                            if (it.isCurrent()) it.copy(error = result.message, needsData = result.reason == PlanFailure.MISSING_DATA) else it
                        }
                        return@launch
                    }
                }
            }
            // Le temps de poser le point suivant : inutile de préparer l'itinéraire entier entre deux appuis.
            delay(SETTLE_MS)
            _planner.update { if (it.isCurrent()) it.copy(computing = true) else it }
            when (val result = routes.route(sketch.waypoints, bike, preference, power)) {
                is RouteResult.Found -> _planner.update {
                    if (it.isCurrent()) it.copy(computing = false, options = listOf(RouteOption(result.route, listOf(preference))), selected = 0) else it
                }
                is RouteResult.Failed -> _planner.update {
                    if (it.isCurrent()) it.copy(computing = false, error = result.message, needsData = result.reason == PlanFailure.MISSING_DATA) else it
                }
            }
        }
    }

    /** Le tracé à dessiner : chaque tronçon tel qu'il est calculé, ou tout droit en attendant. */
    private fun draftOf(pairs: List<Pair<LatLon, LatLon>>, known: Array<Route?>): RouteDraft {
        var distance = 0.0
        var ascent = 0.0
        var duration = 0.0
        val lines = pairs.mapIndexed { i, (from, to) ->
            val leg = known[i]
            if (leg == null) listOf(from, to) else {
                distance += leg.distanceM
                ascent += leg.ascentM
                duration += leg.durationS
                leg.points
            }
        }
        return RouteDraft(lines, distance, ascent, duration, complete = known.all { it != null })
    }

    /** Remplace « Point sur la carte » par l'adresse la plus proche, si le réseau répond. */
    private fun nameLater(position: LatLon) {
        scope.launch {
            val name = runCatching { geocoder.reverse(position) }.getOrNull() ?: return@launch
            synchronized(lock) { history.amend { it.renamed(position, MAP_POINT, name) } }
            _planner.update { state ->
                state.copy(points = state.points.map { if (it.position == position && it.label == MAP_POINT) it.copy(label = name) else it })
            }
        }
    }

    /**
     * Sa propre position, pour en faire un point du tracé : celle du GPS de préférence. S'il cherche encore ses
     * satellites (on prépare souvent sa sortie en intérieur), la position approchée du téléphone fait l'affaire
     * quand elle est assez fine : au départ réel, le guidage se recale de toute façon sur le GPS.
     */
    private suspend fun currentPosition(): LatLon? {
        val known = withTimeoutOrNull(POSITION_TIMEOUT_MS) { gps.positions.first() }
        val fix = when {
            known == null -> null
            !known.approximate -> known
            // Le GPS n'a pas encore répondu : on lui laisse quelques secondes avant de se contenter de l'approché.
            else -> withTimeoutOrNull(PRECISE_WAIT_MS) { gps.fixes.first() }
                ?: gps.last?.takeIf { (it.fix.accuracyM ?: Double.MAX_VALUE) <= START_ACCURACY_M }
        }
        return fix?.let { LatLon(it.fix.lat, it.fix.lon) }
    }

    // --- Guidage ----------------------------------------------------------------------------------------------

    /** Démarre le guidage sur la proposition choisie. */
    fun startGuidance() {
        val state = _planner.value
        val option = state.selectedOption ?: return
        val destination = state.importedName ?: if (state.loop) LOOP_DESTINATION
        else state.points.lastOrNull()?.label?.takeIf { it != MAP_POINT && it != MY_POSITION } ?: "Arrivée"
        begin(option.route, state.bike, option.preferences.firstOrNull() ?: RoutePreference.FAST, destination, followOnly = state.isImported)
        _planner.update { it.copy(open = false) }
    }

    /**
     * Où dessiner la position sur la carte pendant le guidage : sur l'itinéraire tant qu'on le suit (voir
     * [RouteFollower.snap]), sinon null et la carte montre la position telle que le GPS la donne.
     */
    fun snapToRoute(position: LatLon, accuracyM: Double?): RouteSnap? = follower?.snap(position, accuracyM)

    fun stopGuidance() {
        guidanceJob?.cancel()
        guidanceJob = null
        follower = null
        _guidance.value = null
        voice.release()
    }

    /**
     * Le guidage s'arrête avec la sortie : à chaque fois que [rideEnds] annonce une sortie terminée (enregistrée, ou
     * trop courte pour l'être), le guidage en cours est arrêté.
     *
     * Sans cela, « Terminer » laissait le bandeau de guidage et le tracé sur la carte alors que la sortie était
     * finie (signalé par l'auteur le 28/11/2026) : il fallait encore penser à fermer le bandeau. L'inverse n'est pas
     * vrai : arrêter le guidage laisse l'enregistrement continuer.
     */
    fun endWith(rideEnds: Flow<*>): Job = scope.launch { rideEnds.collect { stopGuidance() } }

    private fun begin(route: Route, bike: BikeType, preference: RoutePreference, destination: String, followOnly: Boolean) {
        guidanceJob?.cancel()
        val first = RouteFollower(route)
        follower = first
        announcer = GuidanceAnnouncer()
        _guidance.value = GuidanceState(route, first.state, bike, preference, destination, followOnly = followOnly)
        if (prefs.value.voiceGuidance) voice.prepare()
        guidanceJob = scope.launch(serial) {
            var lastProgress: Double? = null
            var lastMonoMs = 0L
            var speed: Double? = null
            var lastRerouteMs = 0L
            var arrivedAtMs: Long? = null
            gps.fixes.collect { gpsFix ->
                val fix = gpsFix.fix
                val current = _guidance.value ?: return@collect
                val f = follower ?: return@collect
                val nav = f.update(LatLon(fix.lat, fix.lon), fix.accuracyM, fix.monoMs)
                // Vitesse le long de l'itinéraire : celle du GPS si elle existe, sinon déduite de la progression.
                val previous = lastProgress
                speed = fix.speedMps ?: if (previous != null && fix.monoMs > lastMonoMs) {
                    ((nav.progressM - previous) / ((fix.monoMs - lastMonoMs) / 1000.0)).coerceIn(0.0, 20.0)
                } else speed
                lastProgress = nav.progressM
                lastMonoMs = fix.monoMs
                // Le guidage a pu être arrêté, ou son itinéraire remplacé, pendant ce calcul (l'arrêt vient d'un autre
                // fil) : on ne met à jour que celui qu'on suivait, et jamais un guidage qui n'existe plus. Écrire
                // l'état lu une ligne plus haut le ferait revenir, bandeau figé et tracé compris.
                val shown = _guidance.updateAndGet { if (it != null && it.route === current.route) it.copy(nav = nav) else it }
                if (shown == null || shown.route !== current.route) return@collect

                for (announcement in announcer.update(nav, speed)) announce(announcement)

                if (nav.arrived) {
                    val since = arrivedAtMs ?: fix.monoMs.also { arrivedAtMs = it }
                    if (fix.monoMs - since > ARRIVAL_LINGER_MS) stopGuidance()
                } else if (nav.isOffRoute && !current.followOnly && !current.rerouting && fix.monoMs - lastRerouteMs > REROUTE_PERIOD_MS) {
                    lastRerouteMs = fix.monoMs
                    reroute(current.route, LatLon(fix.lat, fix.lon), nav.progressM)
                }
            }
        }
    }

    private fun announce(announcement: Announcement) {
        val current = prefs.value
        if (current.voiceGuidance) {
            voice.prepare()
            voice.speak(announcement.text)
        }
        if (current.vibrateGuidance) voice.vibrate(announcement.kind)
    }

    /** On s'est écarté : nouvel itinéraire depuis la position, par les étapes pas encore atteintes. */
    private fun reroute(route: Route, position: LatLon, progressM: Double) {
        _guidance.update { it?.copy(rerouting = true) }
        scope.launch(serial) {
            val state = _guidance.value ?: return@launch
            val remainingVias = route.waypoints.drop(1).dropLast(1).filter { progressOf(route, it) > progressM + VIA_PASSED_M }
            val waypoints = listOf(position) + remainingVias + route.waypoints.last()
            val fresh = runCatching { routes.reroute(waypoints, state.bike, state.preference, prefs.value.riderPowerW) }.getOrNull()
            // Le guidage a pu être arrêté ou remplacé pendant le calcul : chaque écriture ne vaut que pour le guidage
            // de cet itinéraire-là, et ne fait jamais revenir un guidage arrêté.
            if (fresh == null) {
                _guidance.update { if (it != null && it.route === route) it.copy(rerouting = false) else it }
                return@launch
            }
            // Le nouvel itinéraire garde les étapes d'origine comme repères.
            val kept = Route(
                fresh.points, fresh.elevations, fresh.distances, fresh.durationS, fresh.ascentM, fresh.descentM,
                fresh.instructions, waypoints, fresh.mix,
            )
            val next = RouteFollower(kept)
            val shown = _guidance.updateAndGet {
                if (it != null && it.route === route) it.copy(route = kept, nav = next.state, rerouting = false) else it
            }
            if (shown == null || shown.route !== kept) return@launch
            follower = next
            announcer = GuidanceAnnouncer()
            if (prefs.value.voiceGuidance) voice.speak(GuidancePhrases.REROUTED)
        }
    }

    /** Rang du point de la trace le plus proche de [target], cherché à partir du rang [from] (le premier s'il y en a plusieurs). */
    private fun nearestIndex(route: Route, target: LatLon, from: Int): Int {
        var best = from
        var bestM = Double.MAX_VALUE
        for (i in from until route.points.size) {
            // Calcul local, léger : il s'agit seulement de comparer des distances entre elles.
            val d = Geo.distanceToSegmentM(target, route.points[i], route.points[i]).distanceM
            if (d < bestM) {
                bestM = d
                best = i
            }
        }
        return best
    }

    /** Distance, le long de l'itinéraire, du point de la trace le plus proche de [target]. */
    private fun progressOf(route: Route, target: LatLon): Double {
        var best = Double.MAX_VALUE
        var along = 0.0
        for (i in 0 until route.points.size - 1) {
            val projection = Geo.distanceToSegmentM(target, route.points[i], route.points[i + 1])
            if (projection.distanceM < best) {
                best = projection.distanceM
                along = route.distances[i] + projection.fraction * (route.distances[i + 1] - route.distances[i])
            }
        }
        return along
    }

    companion object {
        const val MAP_POINT = "Point sur la carte"
        const val MY_POSITION = "Ma position"
        const val NO_POSITION = "Position inconnue : touche la carte pour placer le départ."
        const val TOO_MANY_POINTS = "Un itinéraire a ${Sketch.MAX_POINTS} points au plus : déplace ceux qui sont posés."
        /** Ce que le guidage annonce comme destination d'une boucle. */
        const val LOOP_DESTINATION = "Retour au départ"
        /** Tronçons gardés en mémoire : de quoi retoucher longuement un grand parcours sans rien recalculer. */
        private const val MAX_LEGS = 240
        /** Le tracé doit rester tel quel ce temps-là avant qu'on prépare l'itinéraire entier. */
        private const val SETTLE_MS = 350L
        private const val POSITION_TIMEOUT_MS = 8_000L
        /** Temps laissé à la recherche des noms de rue d'un ancien trajet avant de l'afficher sans eux. */
        private const val NAMING_TIMEOUT_MS = 2_500L
        private const val PRECISE_WAIT_MS = 3_000L
        /** Une position approchée plus floue que cela ne peut pas servir de point de départ. */
        private const val START_ACCURACY_M = 200.0
        private const val REROUTE_PERIOD_MS = 20_000L
        private const val ARRIVAL_LINGER_MS = 45_000L
        private const val VIA_PASSED_M = 80.0
        private const val MAX_IMPORT_POINTS = 6_000
        private const val IMPORT_ASCENT_THRESHOLD_M = 5.0
        /** Allure forfaitaire pour estimer la durée d'une trace importée (18 km/h). */
        private const val IMPORT_SPEED_MPS = 5.0

        /** Transforme une trace enregistrée ou importée en itinéraire à suivre, ou null si elle est trop courte. */
        fun routeFromTrack(points: List<TrackPoint>): Route? {
            val distinct = ArrayList<TrackPoint>(points.size)
            for (p in points) {
                val last = distinct.lastOrNull()
                if (last == null || last.lat != p.lat || last.lon != p.lon) distinct.add(p)
            }
            if (distinct.size < 2) return null
            var kept: List<TrackPoint> = distinct
            // Une trace très dense (un point par seconde pendant des heures) est allégée sans changer son dessin.
            var tolerance = 1.0
            while (kept.size > MAX_IMPORT_POINTS) {
                val indices = Simplify.indices(distinct.map { LatLon(it.lat, it.lon) }, tolerance)
                kept = indices.map { distinct[it] }
                tolerance *= 2
            }
            val line = kept.map { LatLon(it.lat, it.lon) }
            val distances = Route.cumulativeDistances(line)
            if (distances.last() < 50.0) return null
            val elevations = if (kept.all { it.altitudeM != null }) DoubleArray(kept.size) { kept[it].altitudeM!! } else null
            val accumulator = AscentAccumulator(IMPORT_ASCENT_THRESHOLD_M)
            elevations?.forEach { accumulator.add(it) }
            return Route(
                points = line,
                elevations = elevations,
                distances = distances,
                durationS = distances.last() / IMPORT_SPEED_MPS,
                ascentM = accumulator.ascentM,
                descentM = accumulator.descentM,
                instructions = listOf(Instruction(line.size - 1, distances.last(), Maneuver.ARRIVE)),
                waypoints = listOf(line.first(), line.last()),
            )
        }
    }
}
