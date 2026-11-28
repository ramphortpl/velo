package fr.velogo.app.nav

import android.app.ActivityManager
import android.content.Context
import fr.velogo.app.elevation.ReliefSource
import fr.velogo.app.offline.OfflineStore
import fr.velogo.core.geo.LatLon
import fr.velogo.core.nav.BikeType
import fr.velogo.core.nav.RoadTiles
import fr.velogo.core.nav.Route
import fr.velogo.core.nav.RoutePreference
import fr.velogo.core.nav.StreetNamer
import fr.velogo.core.ride.AscentAccumulator
import fr.velogo.routing.BRouterPlanner
import fr.velogo.routing.PlanCancel
import fr.velogo.routing.PlanFailure
import fr.velogo.routing.PlanOutcome
import fr.velogo.routing.PlanRequest
import fr.velogo.routing.RoutingProfiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/** Un itinéraire prêt à être suivi, avec ce qu'il privilégie (rien pour un trajet enregistré ou importé). */
data class RouteOption(
    val route: Route,
    val preferences: List<RoutePreference>,
)

/** Le résultat d'un calcul : un itinéraire, ou la raison pour laquelle il n'y en a pas. */
sealed interface RouteResult {
    class Found(val route: Route) : RouteResult
    class Failed(val reason: PlanFailure, val message: String) : RouteResult
}

/**
 * Calcule les itinéraires, entièrement sur le téléphone (moteur BRouter embarqué et données d'itinéraire des
 * régions téléchargées).
 *
 * Deux calculs : un **tronçon** entre deux points ([leg]), pour dessiner le tracé au fur et à mesure qu'on pose des
 * points sur la carte, et l'**itinéraire entier** ([route]), avec ses consignes et le nom des rues, qu'on suivra.
 * Tous deux s'interrompent dès que la coroutine qui les attend est annulée : poser un point de plus n'attend pas la
 * fin des calculs lancés pour le précédent.
 */
class RouteService(
    private val context: Context,
    private val store: OfflineStore,
    private val relief: ReliefSource,
) {
    private val planner: BRouterPlanner by lazy {
        val profiles = File(context.filesDir, "brouter")
        RoutingProfiles.install(profiles)
        val memoryClass = context.getSystemService(ActivityManager::class.java)?.memoryClass ?: 64
        BRouterPlanner(profiles, memoryClass)
    }

    /** Vrai si des données d'itinéraire sont installées (sinon, inutile de proposer un calcul). */
    val hasData: Boolean get() = store.hasRoutingData

    /** Un seul calcul à la fois (BRouter est gourmand en mémoire), sur un fil d'exécution à lui. */
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "velogo-itineraire").apply { isDaemon = true } }

    /**
     * Un tronçon du tracé en construction, de [from] à [to] : sa ligne, sa distance, son dénivelé (celui du relief
     * hors ligne quand il existe) et sa durée. Sans le nom des rues, qui ne sert qu'au guidage.
     */
    suspend fun leg(from: LatLon, to: LatLon, bike: BikeType, preference: RoutePreference, powerW: Int): RouteResult =
        when (val outcome = plan(PlanRequest(listOf(from, to), bike, preference, powerW = powerW, timeoutS = LEG_TIMEOUT_S))) {
            is PlanOutcome.Found -> RouteResult.Found(withContext(Dispatchers.Default) { refine(outcome.route) })
            is PlanOutcome.Failed -> RouteResult.Failed(outcome.reason, message(outcome.reason))
        }

    /**
     * L'itinéraire entier par [waypoints] (départ, étapes, arrivée), prêt à être suivi : consignes de virage, nom
     * des rues quand la carte du téléphone les connaît, profil du relief hors ligne.
     */
    suspend fun route(waypoints: List<LatLon>, bike: BikeType, preference: RoutePreference, powerW: Int, timeoutS: Int = ROUTE_TIMEOUT_S): RouteResult =
        when (val outcome = plan(PlanRequest(waypoints, bike, preference, powerW = powerW, timeoutS = timeoutS))) {
            is PlanOutcome.Found -> RouteResult.Found(withContext(Dispatchers.Default) { named(refine(outcome.route), namer()) })
            is PlanOutcome.Failed -> RouteResult.Failed(outcome.reason, message(outcome.reason))
        }

    /** Recalcul en cours de guidage : l'itinéraire, ou null s'il n'a pas pu être refait à temps. */
    suspend fun reroute(waypoints: List<LatLon>, bike: BikeType, preference: RoutePreference, powerW: Int): Route? =
        (route(waypoints, bike, preference, powerW, REROUTE_TIMEOUT_S) as? RouteResult.Found)?.route

    /**
     * Lance un calcul sur le fil réservé et attend son résultat. Si la coroutine est annulée entre-temps, le calcul
     * est interrompu (voir [PlanCancel]) : il ne retient pas le fil pour rien.
     */
    private suspend fun plan(request: PlanRequest): PlanOutcome {
        val segments = store.routingDirectory() ?: return PlanOutcome.Failed(PlanFailure.MISSING_DATA, "pas de données")
        return suspendCancellableCoroutine { continuation ->
            val cancel = PlanCancel()
            val task = worker.submit {
                val outcome = try {
                    planner.plan(segments, request, cancel)
                } catch (e: Throwable) {
                    PlanOutcome.Failed(PlanFailure.ERROR, e.message ?: e.toString())
                }
                if (continuation.isActive) continuation.resume(outcome)
            }
            continuation.invokeOnCancellation {
                cancel.cancel()
                task.cancel(false)
            }
        }
    }

    /**
     * Le même itinéraire, avec le nom des rues dans ses consignes quand la carte hors ligne du téléphone les
     * connaît. Sert aux trajets enregistrés par une version de l'appli qui ne les retenait pas encore.
     */
    suspend fun withStreetNames(route: Route): Route = withContext(Dispatchers.Default) { named(route, namer()) }

    /** Lecteur des noms de rue dans le fond de carte hors ligne, ou null s'il n'est pas assez détaillé ici. */
    private fun namer(): StreetNamer? {
        val base = store.tiles.base
        val zoom = minOf(StreetNamer.DEFAULT_ZOOM, base.maxZoom)
        return if (zoom < MIN_NAMES_ZOOM) null else StreetNamer(RoadTiles { z, x, y -> base.tile(z, x, y) }, zoom)
    }

    /** Un nom de rue est un confort : si la carte est illisible, l'itinéraire reste bon sans lui. */
    private fun named(route: Route, namer: StreetNamer?): Route =
        if (namer == null) route else runCatching { namer.named(route) }.getOrDefault(route)

    /**
     * Remplace le profil d'altitude de BRouter (maille de 30 m) par celui du relief hors ligne quand il couvre
     * tout l'itinéraire : le dénivelé annoncé est alors celui qu'on mesurera en roulant.
     */
    private fun refine(route: Route): Route {
        if (!relief.isAvailable) return route
        val elevations = DoubleArray(route.points.size)
        for ((i, p) in route.points.withIndex()) {
            elevations[i] = relief.altitude(p.lat, p.lon) ?: return route
        }
        val accumulator = AscentAccumulator(RELIEF_ASCENT_THRESHOLD_M)
        for (e in elevations) accumulator.add(e)
        return route.withElevations(elevations, accumulator.ascentM, accumulator.descentM)
    }

    companion object {
        private const val LEG_TIMEOUT_S = 30
        private const val ROUTE_TIMEOUT_S = 60
        private const val REROUTE_TIMEOUT_S = 25
        private const val RELIEF_ASCENT_THRESHOLD_M = 3.0
        /** En dessous de ce zoom, le fond de carte ne porte pas le nom des petites rues. */
        private const val MIN_NAMES_ZOOM = 14

        /** Explication à montrer quand le calcul échoue. */
        fun message(reason: PlanFailure): String = when (reason) {
            PlanFailure.MISSING_DATA -> "La carte de cette zone n'est pas sur le téléphone."
            PlanFailure.POINT_OFF_NETWORK -> "Ce point est trop loin d'une route ou d'un chemin : déplace-le."
            PlanFailure.NO_ROUTE -> "Aucun itinéraire à vélo ne relie ces points."
            PlanFailure.TIMEOUT -> "Calcul trop long : rapproche les points."
            PlanFailure.ERROR -> "Le calcul de l'itinéraire a échoué."
        }
    }
}
