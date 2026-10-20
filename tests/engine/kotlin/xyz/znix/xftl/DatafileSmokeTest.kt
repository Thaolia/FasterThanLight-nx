package xyz.znix.xftl

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import xyz.znix.xftl.sys.PlatformSpecific
import xyz.znix.xftl.sys.XmlParsers
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/**
 * Headless smoke test of the extracted engine: opens the player's ftl.dat (system property
 * `ftl.dat`, set by the Gradle test task), reads and parses the blueprints, and builds the
 * BlueprintManager through the Slipstream patcher with no mods. Skipped when ftl.dat is absent.
 */
class DatafileSmokeTest {
    private lateinit var datFile: File

    @Before
    fun setUp() {
        datFile = File(System.getProperty("ftl.dat") ?: "")
        assumeTrue("ftl.dat not found at $datFile", datFile.isFile)
        val saveDir = Files.createTempDirectory("wormhole-test")
        PlatformSpecific.install(object : PlatformSpecific() {
            override val saveGamePath: Path get() = saveDir
            override fun findRunningInstanceDat(): Path? = null
        })
        Files.createDirectories(PlatformSpecific.INSTANCE.modsDirectory)
    }

    @Test
    fun vanillaDatafileIndexesAndReadsEntries() {
        val dat = VanillaDatafile(datFile)
        val entries = dat.getAllFiles()
        assertTrue("expected thousands of entries, got ${entries.size}", entries.size > 1000)
        assertTrue(dat.containsFile("data/blueprints.xml"))

        val xml = String(dat.read(dat["data/blueprints.xml"]), Charsets.UTF_8)
        assertTrue(xml.contains("<shipBlueprint"))
        val document = XmlParsers.builder().build(xml.reader())
        val ships = document.rootElement.getChildren("shipBlueprint")
        assertTrue("expected the player ships, got ${ships.size}", ships.size >= 20)
    }

    @Test
    fun blueprintManagerLoadsThroughSlipstreamPatcher() {
        val datafile = Datafile.loadWithMods(VanillaDatafile(datFile))
        assertTrue(datafile.getAllFiles().size > 1000)
        val blueprints = BlueprintManager(datafile, true)
        assertTrue(blueprints.toString().isNotEmpty())
    }
}
