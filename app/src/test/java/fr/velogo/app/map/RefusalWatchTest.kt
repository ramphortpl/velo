package fr.velogo.app.map

import fr.velogo.app.map.RefusalWatch.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Quand conclure que Mapbox refuse d'envoyer une carte : assez vite pour ne pas laisser une carte noire, pas au
 * premier refus passager. Aucune carte ici, seulement le compte des refus et l'heure qu'on lui donne.
 */
class RefusalWatchTest {

    private val grace = RefusalWatch.GRACE_MS

    @Test
    fun `le message de refus du kit est reconnu`() {
        // Relevé tel quel dans le journal de l'émulateur (fabrication n° 39, images satellite d'un compte d'essai).
        assertTrue(RefusalWatch.isRefusal("Failed to load tile: HTTP status code 429. Too Many Requests"))
        assertTrue(RefusalWatch.isRefusal("Failed to load style: HTTP status code 401"))
        assertTrue(RefusalWatch.isRefusal("Failed to load source: HTTP status code 403. Forbidden"))
    }

    @Test
    fun `une panne n'est pas un refus`() {
        assertFalse(RefusalWatch.isRefusal(null))
        assertFalse(RefusalWatch.isRefusal(""))
        assertFalse(RefusalWatch.isRefusal("Failed to load tile: HTTP status code 404"))
        assertFalse(RefusalWatch.isRefusal("Failed to load tile: HTTP status code 500"))
        assertFalse(RefusalWatch.isRefusal("Failed to load tile: HTTP status code 4290"))
        assertFalse(RefusalWatch.isRefusal("Failed to load tile: Unable to resolve host \"api.mapbox.com\""))
        assertFalse(RefusalWatch.isRefusal("Couldn't connect to server"))
    }

    @Test
    fun `quatre refus d'affilee puis le delai de grace`() {
        val watch = RefusalWatch()
        assertFalse(watch.isHopeless("mapbox-satellite", 0))
        assertEquals(Verdict.NOTHING, watch.refused("mapbox-satellite", 1_000))
        assertEquals(Verdict.NOTHING, watch.refused("mapbox-satellite", 1_001))
        assertEquals(Verdict.NOTHING, watch.refused("mapbox-satellite", 1_002))
        assertFalse(watch.isHopeless("mapbox-satellite", 60_000))
        // Le quatrième atteint le seuil : c'est le moment de programmer la vérification.
        assertEquals(Verdict.CHECK_LATER, watch.refused("mapbox-satellite", 1_003))
        assertFalse(watch.isHopeless("mapbox-satellite", 1_003))
        assertFalse(watch.isHopeless("mapbox-satellite", 1_003 + grace - 1))
        assertTrue(watch.isHopeless("mapbox-satellite", 1_003 + grace))
        // Les refus suivants n'annoncent pas un nouveau seuil et ne repoussent pas l'échéance.
        assertEquals(Verdict.NOTHING, watch.refused("mapbox-satellite", 1_500))
        assertTrue(watch.isHopeless("mapbox-satellite", 1_003 + grace))
    }

    @Test
    fun `une tuile arrivee efface les refus d'affilee`() {
        val watch = RefusalWatch()
        repeat(3) { watch.refused("composite", 100L + it) }
        assertEquals(listOf("composite"), watch.doubted())
        watch.served("composite")
        assertTrue(watch.doubted().isEmpty())
        // Le compte repart de zéro : trois nouveaux refus ne suffisent pas.
        repeat(3) { assertEquals(Verdict.NOTHING, watch.refused("composite", 200L + it)) }
        assertFalse(watch.isHopeless("composite", 60_000))
    }

    @Test
    fun `une salve de refus suivie de tuiles n'est pas un refus du fond`() {
        val watch = RefusalWatch()
        // Les réponses arrivent dans le désordre : quatre refus d'abord (Mapbox limite le débit), puis des tuiles.
        repeat(3) { watch.refused("composite", 0) }
        assertEquals(Verdict.CHECK_LATER, watch.refused("composite", 0))
        watch.served("composite")
        assertFalse(watch.isHopeless("composite", grace))
        assertFalse(watch.isHopeless("composite", 10 * grace))
    }

    @Test
    fun `un seuil atteint de nouveau repart de sa propre heure`() {
        val watch = RefusalWatch()
        repeat(4) { watch.refused("composite", 0) }
        watch.served("composite")
        // Nouvelle série, deux secondes plus tard : la vérification programmée pour la première ne doit pas conclure.
        repeat(3) { watch.refused("composite", 2_000) }
        assertEquals(Verdict.CHECK_LATER, watch.refused("composite", 2_000))
        assertFalse(watch.isHopeless("composite", grace + 50))
        assertTrue(watch.isHopeless("composite", 2_000 + grace))
    }

    @Test
    fun `chaque source a son compte`() {
        val watch = RefusalWatch()
        // Le fond satellite d'un compte d'essai : les images sont refusées, les noms et les routes arrivent.
        repeat(3) {
            watch.refused("mapbox-satellite", 0)
            watch.served("composite")
        }
        assertEquals(Verdict.CHECK_LATER, watch.refused("mapbox-satellite", 0))
        watch.served("composite")
        assertTrue(watch.isHopeless("mapbox-satellite", grace))
        assertFalse(watch.isHopeless("composite", grace))
        assertEquals(listOf("mapbox-satellite"), watch.doubted())
    }

    @Test
    fun `la description d'une source refusee suffit`() {
        val watch = RefusalWatch()
        // Sans sa description, aucune tuile de la source ne sera demandée : il n'y aura pas d'autre refus à compter.
        assertEquals(Verdict.CHECK_LATER, watch.refused("mapbox-satellite", 500, whole = true))
        assertFalse(watch.isHopeless("mapbox-satellite", 500))
        assertTrue(watch.isHopeless("mapbox-satellite", 500 + grace))
        // Si elle finit par arriver et que des tuiles suivent, tout est oublié.
        watch.served("mapbox-satellite")
        assertFalse(watch.isHopeless("mapbox-satellite", 60_000))
    }

    @Test
    fun `des refus qui durent concluent meme si des tuiles semblent arriver`() {
        val watch = RefusalWatch()
        // Ce qui s'est passé à la fabrication n° 41 : une « preuve » d'arrivée trompeuse effaçait le compte à chaque
        // fois. Première salve de refus, puis le kit redemande les tuiles seize secondes plus tard.
        repeat(30) {
            assertTrue(watch.refused("mapbox-satellite", 1_000L + it * 40) != Verdict.LASTING)
            watch.served("mapbox-satellite")
        }
        assertFalse(watch.isHopeless("mapbox-satellite", 10_000))
        // Refusées encore : ce n'était pas passager.
        assertEquals(Verdict.LASTING, watch.refused("mapbox-satellite", 17_000))
    }

    @Test
    fun `quelques refus etales ne sont pas des refus qui durent`() {
        val watch = RefusalWatch()
        // Onze refus en vingt secondes : pas assez. Chacun est suivi d'une tuile arrivée.
        repeat(11) {
            assertEquals(Verdict.NOTHING, watch.refused("composite", it * 2_000L))
            watch.served("composite")
        }
        // Puis plus rien pendant plus d'une minute : une nouvelle série commence, l'ancienne ne compte plus.
        val later = 22_000L + RefusalWatch.QUIET_MS + 1
        repeat(3) {
            assertEquals(Verdict.NOTHING, watch.refused("composite", later + it))
            watch.served("composite")
        }
    }

    @Test
    fun `une salve dense mais breve n'est pas des refus qui durent`() {
        val watch = RefusalWatch()
        // Quarante refus en une seconde, tous effacés par des tuiles arrivées : il faut aussi que cela dure.
        repeat(40) {
            assertEquals(Verdict.NOTHING, watch.refused("composite", it * 25L))
            watch.served("composite")
        }
        assertFalse(watch.isHopeless("composite", 5_000))
    }

    @Test
    fun `un autre fond repart de rien`() {
        val watch = RefusalWatch()
        repeat(4) { watch.refused("mapbox-satellite", 0) }
        watch.reset()
        assertFalse(watch.isHopeless("mapbox-satellite", 60_000))
        assertEquals(Verdict.NOTHING, watch.refused("mapbox-satellite", 60_000))
        assertTrue(RefusalWatch().doubted().isEmpty())
    }

    @Test
    fun `le jeu de tuiles se lit dans l'adresse d'une tuile`() {
        // La forme relevée dans le journal du kit (fabrication n° 41).
        assertEquals("mapbox.satellite", RefusalWatch.tileset("mapbox://tiles/mapbox.satellite/17/68871/48503@2x.png"))
        assertEquals(
            "mapbox.mapbox-streets-v8,mapbox.mapbox-terrain-v2,mapbox.mapbox-bathymetry-v2",
            RefusalWatch.tileset("mapbox://tiles/mapbox.mapbox-streets-v8,mapbox.mapbox-terrain-v2,mapbox.mapbox-bathymetry-v2/14/8581/6045.vector.pbf"),
        )
        // La forme d'une adresse internet complète : le jeton qui la suit n'est jamais gardé.
        val full = "https://api.mapbox.com/v4/mapbox.mapbox-streets-v8%2Cmapbox.mapbox-terrain-v2/14/8581/6045.vector.pbf?sku=101exemple&access_token=pk.jeton-public-d-exemple"
        assertEquals("mapbox.mapbox-streets-v8,mapbox.mapbox-terrain-v2", RefusalWatch.tileset(full))
        assertFalse(RefusalWatch.tileset(full)!!.contains("pk."))
        // Ce qui n'est pas une tuile : polices, icônes, description d'une source.
        assertNull(RefusalWatch.tileset("mapbox://fonts/mapbox/DIN%20Pro%20Medium/0-255.pbf"))
        assertNull(RefusalWatch.tileset("mapbox://sprites/mapbox/outdoors-v12@2x.png"))
        assertNull(RefusalWatch.tileset("mapbox://mapbox.satellite"))
        assertNull(RefusalWatch.tileset(null))
    }

    @Test
    fun `le jeu de tuiles d'une source se lit dans son adresse`() {
        assertEquals("mapbox.satellite", RefusalWatch.tilesetOfSource("mapbox://mapbox.satellite"))
        assertEquals(
            "mapbox.mapbox-streets-v8,mapbox.mapbox-terrain-v2",
            RefusalWatch.tilesetOfSource("mapbox://mapbox.mapbox-streets-v8,mapbox.mapbox-terrain-v2"),
        )
        assertNull(RefusalWatch.tilesetOfSource(null))
        assertNull(RefusalWatch.tilesetOfSource("mapbox://"))
        // Une source et ses tuiles se retrouvent : c'est ce qui permet d'effacer les refus de la bonne source.
        assertEquals(
            RefusalWatch.tilesetOfSource("mapbox://mapbox.satellite"),
            RefusalWatch.tileset("mapbox://tiles/mapbox.satellite/12/2152/1515@2x.png"),
        )
    }
}
