package app.morphe.patches.all.misc.packagename

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patches.all.misc.EDGE_CANARY_COMPATIBILITY
import app.morphe.patches.all.misc.EDGE_COMPATIBILITY
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.w3c.dom.Element
import java.util.logging.Logger

private val logger = Logger.getLogger("ChangePackageNamePatch")

const val DEFAULT_PACKAGE_NAME = "app.vela.browser"

/** Intune's regex for the browser's GPU processes ("<package>.*:privileged_process[0123]"). */
private const val INTUNE_APP_UTILS = "Lcom/microsoft/intune/mam/client/app/AppUtils;"

/** Component names are class/alias identifiers that code looks up verbatim; they keep their value. */
private val COMPONENT_TAGS = setOf("application", "activity", "activity-alias", "service", "receiver", "provider", "meta-data", "instrumentation")

private val PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

@Suppress("unused")
val changePackageNamePatch = patch(
    name = "Change package name",
    description = "Installs the patched browser under its own package name, next to the original app " +
        "(default $DEFAULT_PACKAGE_NAME). Off by default. Microsoft account sign-in and sync do not work " +
        "under another package.",
    default = false,
) {
    compatibleWith(EDGE_COMPATIBILITY, EDGE_CANARY_COMPATIBILITY)

    val targetPackageName by stringOption(
        key = "packageName",
        default = DEFAULT_PACKAGE_NAME,
        title = "Package name",
        description = "New package name, e.g. $DEFAULT_PACKAGE_NAME.",
    )

    execute {
        var oldPackage = ""
        var newPackage = ""

        document("AndroidManifest.xml").use { document ->
            val manifest = document.documentElement
            oldPackage = manifest.getAttribute("package")
            val chosen = targetPackageName?.trim().takeUnless { it.isNullOrEmpty() } ?: DEFAULT_PACKAGE_NAME
            // Canary keeps a package of its own with the default name, so both can be installed.
            newPackage = if (chosen == DEFAULT_PACKAGE_NAME && oldPackage.endsWith(".canary")) "$chosen.canary" else chosen
            if (!PACKAGE_REGEX.matches(newPackage)) throw PatchException("'$newPackage' is not a valid package name.")
            if (oldPackage == newPackage) return@use

            logger.info("Changing package name from '$oldPackage' to '$newPackage'...")
            manifest.setAttribute("package", newPackage)

            // Permissions, provider authorities, task affinities and process names that carry the
            // package are renamed so the two apps never collide. Component names are not: they
            // name classes, and the app opens e.g. the "<package>.pdf.AnnotationActivity" alias by
            // that literal name.
            val allElements = document.getElementsByTagName("*")
            for (i in 0 until allElements.length) {
                val element = allElements.item(i) as Element
                val attributes = element.attributes
                for (j in 0 until attributes.length) {
                    val attr = attributes.item(j)
                    // Already rewritten above; matching it again would give <new>.<suffix> twice.
                    if (element === manifest && attr.nodeName == "package") continue
                    if (element.tagName in COMPONENT_TAGS && (attr.nodeName == "android:name" || attr.nodeName == "android:targetActivity")) continue
                    val value = attr.nodeValue ?: continue
                    // Provider authorities are a ';'-separated list; rename every entry, or an
                    // entry left on the old package blocks installing next to the original app.
                    val renamed = value.split(';').joinToString(";") { part ->
                        if (part == oldPackage || part.startsWith("$oldPackage.") || part.startsWith("$oldPackage:")) {
                            newPackage + part.removePrefix(oldPackage)
                        } else part
                    }
                    if (renamed != value) attr.nodeValue = renamed
                }
            }
        }

        if (oldPackage.isEmpty() || oldPackage == newPackage) return@execute

        // Intune finds the browser's GPU processes by a package-name regex; keep it matching.
        val clinit = mutableClassDefByOrNull(INTUNE_APP_UTILS)?.methods?.firstOrNull { it.name == "<clinit>" }
        var rewritten = 0
        clinit?.implementation?.instructions?.withIndex()?.toList()?.forEach { (index, instruction) ->
            val literal = ((instruction as? ReferenceInstruction)?.reference as? StringReference)?.string ?: return@forEach
            if (!literal.startsWith("$oldPackage.*:")) return@forEach
            val register = (instruction as OneRegisterInstruction).registerA
            clinit.replaceInstruction(index, "const-string v$register, \"${newPackage + literal.removePrefix(oldPackage)}\"")
            rewritten++
        }
        if (rewritten == 0) logger.warning("Intune GPU-process pattern not found; nothing to update there.")

        logger.info("Package name is now '$newPackage'")
    }
}
