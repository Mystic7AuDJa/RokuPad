package app.rokupad.ecp

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** What /query/device-info tells us. Every field is optional because Roku OS versions differ. */
data class DeviceInfo(
    val serialNumber: String?,
    val deviceId: String?,
    val vendorName: String?,
    val modelName: String?,
    val modelNumber: String?,
    val friendlyName: String?,
    val softwareVersion: String?,
    val powerMode: String?,
    val isTv: Boolean,
    val supportsPrivateListening: Boolean?,
    val raw: Map<String, String>
) {
    /** Name to show in the UI: the user's name for the TV, then the model. */
    val displayName: String
        get() = friendlyName?.takeIf { it.isNotBlank() }
            ?: listOfNotNull(vendorName, modelName).joinToString(" ").ifBlank { null }
            ?: serialNumber ?: "Roku"

    /** True when the TV reports it is fully on (not in standby). */
    val isPoweredOn: Boolean? get() = powerMode?.let { it.equals("PowerOn", ignoreCase = true) }
}

data class RokuApp(val id: String, val name: String, val type: String?, val version: String?)

data class ActiveApp(val id: String?, val name: String, val screensaver: String?)

/**
 * Parsers for the three XML documents ECP returns. Uses the JDK/Android DOM
 * parser with DTDs and external entities switched off.
 */
object EcpXml {

    private fun parse(bytes: ByteArray): Element? {
        if (bytes.isEmpty()) return null
        return try {
            val f = DocumentBuilderFactory.newInstance()
            trySet { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            trySet { f.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            trySet { f.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            trySet { f.isExpandEntityReferences = false }
            f.isNamespaceAware = false
            f.newDocumentBuilder().parse(ByteArrayInputStream(bytes)).documentElement
        } catch (e: Exception) {
            null
        }
    }

    private inline fun trySet(block: () -> Unit) {
        try { block() } catch (_: Exception) { }
    }

    private fun childElements(e: Element): List<Element> {
        val out = ArrayList<Element>()
        val nodes = e.childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n is Element) out.add(n)
        }
        return out
    }

    fun parseDeviceInfo(bytes: ByteArray): DeviceInfo? {
        val root = parse(bytes) ?: return null
        if (root.tagName != "device-info") return null
        val map = LinkedHashMap<String, String>()
        for (c in childElements(root)) map[c.tagName] = c.textContent.trim()
        fun s(k: String) = map[k]?.takeIf { it.isNotEmpty() }
        return DeviceInfo(
            serialNumber = s("serial-number"),
            deviceId = s("device-id"),
            vendorName = s("vendor-name"),
            modelName = s("model-name"),
            modelNumber = s("model-number"),
            friendlyName = s("user-device-name") ?: s("friendly-device-name") ?: s("friendly-model-name"),
            softwareVersion = s("software-version"),
            powerMode = s("power-mode"),
            isTv = s("is-tv")?.equals("true", ignoreCase = true) ?: false,
            supportsPrivateListening = s("supports-private-listening")?.equals("true", ignoreCase = true),
            raw = map
        )
    }

    fun parseApps(bytes: ByteArray): List<RokuApp>? {
        val root = parse(bytes) ?: return null
        if (root.tagName != "apps") return null
        return childElements(root).filter { it.tagName == "app" }.mapNotNull { a ->
            val id = a.getAttribute("id").trim()
            if (id.isEmpty()) null else RokuApp(
                id = id,
                name = a.textContent.trim().ifEmpty { id },
                type = a.getAttribute("type").ifEmpty { null },
                version = a.getAttribute("version").ifEmpty { null }
            )
        }
    }

    fun parseActiveApp(bytes: ByteArray): ActiveApp? {
        val root = parse(bytes) ?: return null
        if (root.tagName != "active-app") return null
        val kids = childElements(root)
        val app = kids.firstOrNull { it.tagName == "app" } ?: return null
        val ss = kids.firstOrNull { it.tagName == "screensaver" }?.textContent?.trim()
        return ActiveApp(
            id = app.getAttribute("id").ifEmpty { null },
            name = app.textContent.trim(),
            screensaver = ss?.ifEmpty { null }
        )
    }
}
