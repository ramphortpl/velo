package fr.velogo.app.map

import java.net.URLDecoder

/**
 * Reconnaît un fond que Mapbox refuse d'envoyer.
 *
 * Quand Mapbox refuse une tuile (limite du compte de l'appli atteinte, service auquel ce compte n'a pas droit, jeton
 * retiré), son kit le note dans le journal et la carte reste vide, sans rien dire à l'utilisateur. On compte donc,
 * pour chaque source du fond, les refus reçus ; deux façons de conclure que la carte ne s'affichera pas :
 *
 * - **vite** : [threshold] refus d'affilée (toute tuile de la source dont l'arrivée est prouvée remet ce compte à
 *   zéro, voir [served]), puis [graceMs] sans qu'aucune n'arrive. Ce délai protège d'une salve de refus passagère :
 *   Mapbox limite aussi le débit, les réponses arrivent dans le désordre, et quelques refus peuvent précéder des
 *   tuiles qui, elles, arrivent ;
 * - **à coup sûr** : des refus qui durent, [lastingCount] au moins sur [lastingMs] ou plus, quoi qu'on ait cru voir
 *   arriver entre-temps. Le kit redemande de lui-même les tuiles refusées, une quinzaine de secondes plus tard : si
 *   elles le sont encore, ce n'était pas passager. C'est un filet de sécurité : il ne dépend pas de la preuve
 *   d'arrivée, qui s'est déjà révélée trompeuse (fabrication n° 41 : le kit annonçait « chargées » des tuiles
 *   qu'il n'avait pas encore demandées, et le fond satellite refusé restait noir).
 *
 * Aucun appel au kit ici : la classe se teste sans lui, et l'heure lui est donnée.
 */
internal class RefusalWatch(
    private val threshold: Int = THRESHOLD,
    private val graceMs: Long = GRACE_MS,
    private val lastingCount: Int = LASTING_COUNT,
    private val lastingMs: Long = LASTING_MS,
    private val quietMs: Long = QUIET_MS,
) {
    /** Ce qu'un refus de plus change. */
    enum class Verdict {
        /** Rien pour l'instant. */
        NOTHING,

        /** Le seuil vient d'être atteint : vérifier dans [GRACE_MS] avec [isHopeless]. */
        CHECK_LATER,

        /** Les refus durent : la carte ne s'affichera pas. */
        LASTING,
    }

    private class Tally {
        /** Refus d'affilée depuis la dernière tuile arrivée, et l'instant où ils ont atteint le seuil. */
        var streak = 0
        var sinceMs = 0L

        /** Refus de la série en cours (des refus que moins de [quietMs] séparent), son début, son dernier refus. */
        var series = 0
        var seriesStartMs = 0L
        var lastMs = 0L
    }

    private val tallies = HashMap<String, Tally>()

    /** Tout oublier : un autre fond se charge. */
    fun reset() = tallies.clear()

    /**
     * [source] vient d'essuyer un refus. [whole] : c'est sa description même qui est refusée, aucune de ses tuiles
     * ne sera donc demandée, et un seul refus suffit à atteindre le seuil.
     */
    fun refused(source: String, nowMs: Long, whole: Boolean = false): Verdict {
        val tally = tallies.getOrPut(source) { Tally() }
        if (tally.series == 0 || nowMs - tally.lastMs > quietMs) {
            tally.series = 0
            tally.seriesStartMs = nowMs
        }
        tally.series++
        tally.lastMs = nowMs
        val before = tally.streak
        tally.streak = if (whole) maxOf(before, threshold) else before + 1
        if (tally.series >= lastingCount && nowMs - tally.seriesStartMs >= lastingMs) return Verdict.LASTING
        if (before < threshold && tally.streak >= threshold) {
            tally.sinceMs = nowMs
            return Verdict.CHECK_LATER
        }
        return Verdict.NOTHING
    }

    /** Une tuile de [source] est arrivée, pour de bon : ses refus d'affilée sont oubliés (pas ceux qui durent). */
    fun served(source: String) {
        tallies[source]?.streak = 0
    }

    /** Vrai si [source] a atteint le seuil depuis au moins [graceMs] sans qu'aucune de ses tuiles soit arrivée. */
    fun isHopeless(source: String, nowMs: Long): Boolean {
        val tally = tallies[source] ?: return false
        return tally.streak >= threshold && nowMs - tally.sinceMs >= graceMs
    }

    /** Les sources qui ont des refus d'affilée en cours : celles dont une tuile arrivée effacerait le compte. */
    fun doubted(): List<String> = tallies.filterValues { it.streak > 0 }.keys.toList()

    companion object {
        /** Refus d'affilée d'une même source avant de s'inquiéter : un écran de téléphone demande au moins quatre tuiles. */
        const val THRESHOLD = 4

        /** Le temps laissé aux autres tuiles de la source pour arriver. */
        const val GRACE_MS = 2_500L

        /** Des refus « qui durent » : au moins douze, étalés sur douze secondes ou plus (le kit redemande après ~16 s). */
        const val LASTING_COUNT = 12
        const val LASTING_MS = 12_000L

        /** Après une minute sans refus, une nouvelle série commence. */
        const val QUIET_MS = 60_000L

        /**
         * Vrai si ce message d'erreur du kit est un refus du service de Mapbox : trop de demandes pour ce compte ou
         * service fermé à ce compte (429), jeton non reconnu (401) ou sans droit (403). Une panne de réseau, une
         * tuile qui n'existe pas (404) ou un serveur en panne (5xx) n'en sont pas.
         *
         * La forme du message a été relevée sur l'émulateur (fabrication n° 39) :
         * « Failed to load tile: HTTP status code 429. Too Many Requests ».
         */
        fun isRefusal(message: String?): Boolean = message != null && REFUSAL.containsMatchIn(message)

        private val REFUSAL = Regex("""status code (401|403|429)\b""", RegexOption.IGNORE_CASE)

        /**
         * Le jeu de tuiles que désigne l'adresse d'une tuile (« mapbox.satellite » pour
         * « mapbox://tiles/mapbox.satellite/17/68871/48503@2x.png »), ou null si elle n'a pas la forme
         * …/jeu/z/x/y. Seulement ce morceau : l'adresse entière peut porter le jeton de l'appli, et ne doit
         * jamais être gardée ni écrite dans le journal.
         */
        fun tileset(url: String?): String? {
            if (url == null) return null
            val path = url.substringBefore('?').substringBefore('#')
            val name = TILE_PATH.find(path)?.groupValues?.get(1) ?: return null
            return runCatching { URLDecoder.decode(name, "UTF-8") }.getOrDefault(name)
        }

        private val TILE_PATH = Regex("""([^/]+)/\d+/\d+/\d+[^/]*$""")

        /** Le jeu de tuiles d'une source d'après l'adresse que lui donne le fond (« mapbox://mapbox.satellite »). */
        fun tilesetOfSource(url: String?): String? =
            url?.substringBefore('?')?.removePrefix("mapbox://")?.trim('/')?.takeIf { it.isNotBlank() }
    }
}
