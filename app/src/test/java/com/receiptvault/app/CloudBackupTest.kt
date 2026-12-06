package com.receiptvault.app

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.w3c.dom.Element
import org.xmlpull.v1.XmlPullParser

/**
 * docs/CONSTRAINTS.md, rule 17: Android's cloud backup is off. The merged manifest says `allowBackup="false"` and
 * points at `data_extraction_rules.xml`, which excludes every domain from cloud backup and device-to-device transfer
 * and includes nothing.
 */
@RunWith(AndroidJUnit4::class)
class CloudBackupTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun allowBackupIsFalse() {
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    /** Robolectric does not fill ApplicationInfo's extraction rules, so this reads the merged manifest itself. */
    @Test
    fun theMergedManifestUsesTheDataExtractionRules() {
        val config = Properties().apply {
            CloudBackupTest::class.java.classLoader!!
                .getResourceAsStream("com/android/tools/test_config.properties")
                .use { load(it) }
        }
        val manifest = File(config.getProperty("android_merged_manifest"))
        val application = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(manifest)
            .getElementsByTagName("application").item(0) as Element
        val android = "http://schemas.android.com/apk/res/android"
        assertEquals("false", application.getAttributeNS(android, "allowBackup"))
        assertEquals("@xml/data_extraction_rules", application.getAttributeNS(android, "dataExtractionRules"))
    }

    @Test
    fun theDataExtractionRulesExcludeEveryDomain_andIncludeNothing() {
        val rules = mutableMapOf<String, MutableList<Pair<String, String?>>>()
        var section: String? = null
        context.resources.getXml(R.xml.data_extraction_rules).use { parser ->
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                when (parser.depth) {
                    2 -> section = parser.name.also { rules[it] = mutableListOf() }
                    3 -> rules.getValue(section!!) += parser.name to parser.getAttributeValue(null, "domain")
                }
            }
        }
        val excludeAll = listOf("root", "file", "database", "sharedpref", "external").map { "exclude" to it }
        assertEquals(mapOf("cloud-backup" to excludeAll, "device-transfer" to excludeAll), rules)
    }
}
