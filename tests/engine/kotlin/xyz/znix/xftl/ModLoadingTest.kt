package xyz.znix.xftl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import xyz.znix.xftl.augments.AugmentBlueprint
import xyz.znix.xftl.sys.PlatformSpecific
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Mods the way the Switch build loads them: a `mods/` directory under the save path with an
 * `order.txt` naming one mod per line, each a directory or a Slipstream `.ftl` zip holding
 * `data/<file>.xml.append` patches. Checks a plain append (a new augment) and a Slipstream find
 * operation (`mod:findName` + `mod:setValue` on an existing augment's cost). Skipped without ftl.dat.
 */
class ModLoadingTest {
    private lateinit var datFile: File
    private lateinit var modsDir: Path

    private val patch = """
        <augBlueprint name="WORMHOLE_TEST_AUG">
            <title>Wormhole Test Augment</title>
            <desc>Added by the test mod.</desc>
            <cost>77</cost>
            <bp>8</bp>
            <rarity>1</rarity>
            <stackable>true</stackable>
            <value>0.10</value>
        </augBlueprint>
        <mod:findName type="augBlueprint" name="SCRAP_COLLECTOR">
            <mod:findLike type="cost">
                <mod:setValue>123</mod:setValue>
            </mod:findLike>
        </mod:findName>
    """.trimIndent()

    @Before
    fun setUp() {
        datFile = File(System.getProperty("ftl.dat") ?: "")
        assumeTrue("ftl.dat not found at $datFile", datFile.isFile)
        val saveDir = Files.createTempDirectory("wormhole-modtest")
        PlatformSpecific.install(object : PlatformSpecific() {
            override val saveGamePath: Path get() = saveDir
            override fun findRunningInstanceDat(): Path? = null
        })
        modsDir = PlatformSpecific.INSTANCE.modsDirectory
        Files.createDirectories(modsDir)
    }

    @Test
    fun directoryModFromOrderTxtIsApplied() {
        val modDir = modsDir.resolve("wormhole-test-mod")
        Files.createDirectories(modDir.resolve("data"))
        Files.write(modDir.resolve("data/blueprints.xml.append"), patch.toByteArray(Charsets.UTF_8))
        Files.write(modsDir.resolve("order.txt"), "// comment line\nwormhole-test-mod\n".toByteArray(Charsets.UTF_8))

        assertPatched()
    }

    @Test
    fun ftlZipModFromOrderTxtIsApplied() {
        val zip = modsDir.resolve("wormhole-test-mod.ftl")
        ZipOutputStream(Files.newOutputStream(zip)).use { out ->
            out.putNextEntry(ZipEntry("data/blueprints.xml.append"))
            out.write(patch.toByteArray(Charsets.UTF_8))
            out.closeEntry()
        }
        Files.write(modsDir.resolve("order.txt"), "wormhole-test-mod.ftl\n".toByteArray(Charsets.UTF_8))

        assertPatched()
    }

    private fun assertPatched() {
        val datafile = Datafile.loadWithMods(VanillaDatafile(datFile))
        val blueprints = BlueprintManager(datafile, true)

        val added = blueprints.getOrNull("WORMHOLE_TEST_AUG")
        assertNotNull("the appended augment is missing", added)
        assertEquals(77, (added as AugmentBlueprint).cost)

        val patched = blueprints["SCRAP_COLLECTOR"] as AugmentBlueprint
        assertEquals("mod:findName / mod:setValue was not applied", 123, patched.cost)
    }
}
