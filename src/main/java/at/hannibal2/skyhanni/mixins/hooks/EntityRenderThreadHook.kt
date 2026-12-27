package at.hannibal2.skyhanni.mixins.hooks

import at.hannibal2.skyhanni.SkyHanniMod
import at.hannibal2.skyhanni.utils.compat.DrawContextUtils
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

object EntityRenderThreadHook {
    private val loggedCallers: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap())

    private val walker: StackWalker =
        StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE)

    // Called from the SkyHanniMixinPlugin
    @JvmStatic
    fun onEntityAccess(targetMethod: String) {
        if (!DrawContextUtils.hasContext()) return

        val caller = findSkyHanniCaller() ?: return
        val key = "$caller -> $targetMethod"
        if (loggedCallers.add(key)) {
            SkyHanniMod.logger.error("BAD ENTITY CALLER: $caller (target: $targetMethod)")
        }
    }

    private fun findSkyHanniCaller(): String? = walker.walk { stream ->
        stream
            .map { it.declaringClass.name to it.methodName }
            .filter { [className, _] ->
                className.startsWith("at.hannibal2.skyhanni.") &&
                    !className.startsWith("at.hannibal2.skyhanni.mixins.")
            }
            .findFirst()
            .map { [className, methodName] -> "$className#$methodName" }
            .orElse(null)
    }
}
