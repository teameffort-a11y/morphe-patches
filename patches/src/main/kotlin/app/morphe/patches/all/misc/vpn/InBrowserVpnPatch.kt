package app.morphe.patches.all.misc.vpn

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.listApkEntries
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.returnEarly
import app.morphe.patches.all.misc.EDGE_CANARY_COMPATIBILITY
import app.morphe.patches.all.misc.EDGE_COMPATIBILITY
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.util.MethodUtil
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.security.MessageDigest
import java.util.logging.Logger

private const val EXTENSION_PACKAGE = "app.morphe.extension.edgevpn"
private const val EDGE_VPN = "Lapp/morphe/extension/edgevpn/EdgeVpn;"
private const val CHROMIUM_FLAGS = "Lapp/morphe/extension/edgevpn/ChromiumFlags;"
private const val USQUE_BINARY = "Lapp/morphe/extension/edgevpn/UsqueBinary;"

private const val COMMAND_LINE = "Lorg/chromium/base/CommandLine;"
private const val PROXY_CHANGE_LISTENER = "Lorg/chromium/net/ProxyChangeListener;"

private const val ABI = "arm64-v8a"
private const val BINARY_NAME = "libusque.so"
private const val BUNDLED_BINARY = "edgevpn/$ABI/$BINARY_NAME"

private val logger = Logger.getLogger("InBrowserVpnPatch")

/** Loads resources bundled in the patches file (works from the CLI's jar and Manager's DEX loader). */
private object Bundle

@Suppress("unused")
val inBrowserVpnPatch = patch(
    name = "In-browser VPN",
    description = "Adds an Opera-style browser VPN: Cloudflare WARP through usque (MASQUE over HTTP/2 by default, " +
        "or QUIC), or a WARP → WireGuard → WARP chain. Only Edge's traffic goes through it, via a private " +
        "local SOCKS5 port; no system VPN is used. Open it from the \"Browser VPN\" icon or Edge's long-press " +
        "shortcut. arm64 only; adds about 14 MB.",
    default = true,
) {
    compatibleWith(EDGE_COMPATIBILITY, EDGE_CANARY_COMPATIBILITY)

    extendWith("extensions/edgevpn.mpe")

    val launcherIcon by booleanOption(
        key = "launcherIcon",
        default = true,
        title = "Launcher icon",
        description = "Add a separate \"Browser VPN\" icon to the launcher. The long-press shortcut on Edge's icon is always added.",
    )

    execute {
        // region native binary

        val entries = listApkEntries("lib/")
        if (entries.isNotEmpty() && entries.none { it.startsWith("lib/$ABI/") }) {
            throw PatchException("This Edge APK has no $ABI native code; the VPN binary is $ABI only.")
        }

        val binary = Bundle::class.java.classLoader.getResourceAsStream(BUNDLED_BINARY)?.use { it.readBytes() }
            ?: throw PatchException("$BUNDLED_BINARY is missing from the patches file.")
        val sha256 = MessageDigest.getInstance("SHA-256").digest(binary).joinToString("") { "%02x".format(it) }
        val expected = Bundle::class.java.classLoader.getResourceAsStream("$BUNDLED_BINARY.sha256")
            ?.use { it.readBytes().decodeToString().trim().substringBefore(' ') }
        if (expected != null && expected != sha256) {
            throw PatchException("Bundled $BINARY_NAME is damaged (sha256 $sha256, expected $expected).")
        }
        resourceFile("lib/$ABI/$BINARY_NAME", copy = false).apply {
            parentFile.mkdirs()
            writeBytes(binary)
        }
        // The extension refuses a binary on disk that is not this exact build.
        mutableClassDefBy(USQUE_BINARY).method("pinnedSha256").returnEarly(sha256)
        logger.info("Added lib/$ABI/$BINARY_NAME (sha256 $sha256)")

        // endregion

        // region manifest

        var applicationClass: String? = null
        document("AndroidManifest.xml").use { doc ->
            val manifest = doc.documentElement
            val packageName = manifest.getAttribute("package")
            val application = doc.getElementsByTagName("application").item(0) as Element

            applicationClass = application.getAttribute("android:name")
                .takeIf { it.isNotEmpty() }
                ?.let { if (it.startsWith(".")) packageName + it else it }

            // Android only executes files from the native library directory (W^X since API 29), so
            // libusque.so must be extracted there instead of staying inside the APK.
            application.setAttribute("android:extractNativeLibs", "true")

            application.appendChild(
                doc.element("activity",
                    "android:name" to "$EXTENSION_PACKAGE.VpnSettingsActivity",
                    "android:exported" to "false",
                    "android:label" to "Browser VPN",
                    "android:taskAffinity" to "$packageName.edgevpn",
                    "android:configChanges" to "orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|uiMode",
                )
            )
            application.appendChild(
                doc.element("activity",
                    "android:name" to "$EXTENSION_PACKAGE.RestartActivity",
                    "android:exported" to "false",
                    "android:process" to ":edgevpn_restart",
                    "android:excludeFromRecents" to "true",
                    "android:noHistory" to "true",
                )
            )

            if (launcherIcon != false) {
                val alias = doc.element("activity-alias",
                    "android:name" to "$EXTENSION_PACKAGE.LauncherAlias",
                    "android:targetActivity" to "$EXTENSION_PACKAGE.VpnSettingsActivity",
                    "android:exported" to "true",
                    "android:label" to "Browser VPN",
                )
                application.getAttribute("android:icon").takeIf { it.isNotEmpty() }?.let { alias.setAttribute("android:icon", it) }
                application.getAttribute("android:roundIcon").takeIf { it.isNotEmpty() }?.let { alias.setAttribute("android:roundIcon", it) }
                val filter = doc.createElement("intent-filter")
                filter.appendChild(doc.element("action", "android:name" to "android.intent.action.MAIN"))
                filter.appendChild(doc.element("category", "android:name" to "android.intent.category.LAUNCHER"))
                alias.appendChild(filter)
                application.appendChild(alias)
            }
        }

        // endregion

        // region Chromium command line: --proxy-server and the leak guards

        val commandLine = mutableClassDefByOrNull(COMMAND_LINE)
            ?: throw PatchException("$COMMAND_LINE not found; cannot point Chromium at the tunnel.")

        val init = commandLine.methods.singleOrNull {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.params() == listOf("[Ljava/lang/String;")
        } ?: throw PatchException("CommandLine.init(String[]) not found.")

        // init() resets the switches, so ours are appended after it, at every return. The
        // return-void is replaced in place (keeping any branch label on it) and re-added after.
        val returns = init.implementation!!.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_VOID }
            .map { it.index }
        if (returns.isEmpty()) throw PatchException("CommandLine.init has no return-void.")
        returns.reversed().forEach { index ->
            init.replaceInstruction(index, "invoke-static {}, $EDGE_VPN->onCommandLineInit()V")
            init.addInstruction(index + 1, "return-void")
        }

        val append = commandLine.methods.singleOrNull {
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
                it.params() == listOf("Ljava/lang/String;", "Ljava/lang/String;")
        } ?: throw PatchException("CommandLine.appendSwitchWithValue(String, String) not found.")
        val instance = commandLine.fields.singleOrNull {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.type == COMMAND_LINE
        } ?: throw PatchException("CommandLine singleton field not found.")

        mutableClassDefBy(CHROMIUM_FLAGS).apply {
            method("appendMethodName").returnEarly(append.name)
            method("instanceFieldName").returnEarly(instance.name)
        }
        logger.info("CommandLine: init=${init.name}, appendSwitchWithValue=${append.name}, instance=${instance.name}")

        // endregion

        // region system proxy seen by Chromium (backup path)

        mutableClassDefByOrNull(PROXY_CHANGE_LISTENER)?.methods?.singleOrNull {
            it.name == "getProperty" && AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.returnType == "Ljava/lang/String;" && it.params() == listOf("Ljava/lang/String;")
        }?.addInstructions(
            0,
            """
                invoke-static/range { p0 .. p0 }, $EDGE_VPN->proxyProperty(Ljava/lang/String;)Ljava/lang/String;
                move-result-object p0
                return-object p0
            """,
        ) ?: logger.warning("ProxyChangeListener.getProperty not found; relying on the command-line proxy only.")

        // endregion

        // region Application lifecycle

        val appClass = applicationClass ?: throw PatchException("The manifest names no Application class.")
        val appDescriptor = "L" + appClass.replace('.', '/') + ";"

        findInHierarchy(appDescriptor) { it.name == "attachBaseContext" && it.params() == listOf("Landroid/content/Context;") && it.returnType == "V" }
            ?.addInstruction(0, "invoke-static/range { p1 .. p1 }, $EDGE_VPN->attachBaseContext(Landroid/content/Context;)V")
            ?: throw PatchException("$appClass.attachBaseContext not found.")

        // Intune's MAMApplication makes onCreate final and calls onMAMCreate instead.
        (findInHierarchy(appDescriptor) { it.name == "onMAMCreate" && it.params().isEmpty() && it.returnType == "V" }
            ?: findInHierarchy(appDescriptor) { it.name == "onCreate" && it.params().isEmpty() && it.returnType == "V" })
            ?.addInstruction(0, "invoke-static/range { p0 .. p0 }, $EDGE_VPN->onApplicationCreate(Landroid/app/Application;)V")
            ?: throw PatchException("$appClass.onCreate not found.")

        // endregion
    }
}

private fun Method.params() = parameterTypes.map { it.toString() }

private fun MutableClass.method(name: String) = methods.singleOrNull { it.name == name }
    ?: throw PatchException("$type.$name not found in the extension.")

/** The first method matching [predicate] in [descriptor] or its superclasses inside the app (with code). */
private fun findInHierarchy(descriptor: String, predicate: (Method) -> Boolean): MutableMethod? {
    var type: String? = descriptor
    while (type != null) {
        val cls = classDefByOrNull(type) ?: return null
        val hit = cls.methods.firstOrNull { predicate(it) && it.implementation != null }
        if (hit != null) {
            return mutableClassDefBy(cls).methods.first { MethodUtil.methodSignaturesMatch(it, hit) }
        }
        type = cls.superclass
    }
    return null
}

private fun Document.element(tag: String, vararg attributes: Pair<String, String>): Element =
    createElement(tag).apply { attributes.forEach { (k, v) -> setAttribute(k, v) } }
