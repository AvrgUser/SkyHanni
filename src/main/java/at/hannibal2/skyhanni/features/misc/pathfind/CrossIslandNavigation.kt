package at.hannibal2.skyhanni.features.misc.pathfind

import at.hannibal2.skyhanni.data.IslandGraphs
import at.hannibal2.skyhanni.data.IslandGraphs.pathFind
import at.hannibal2.skyhanni.data.IslandType
import at.hannibal2.skyhanni.data.WarpApi
import at.hannibal2.skyhanni.data.model.graph.GraphNode
import at.hannibal2.skyhanni.utils.ChatUtils
import at.hannibal2.skyhanni.utils.LorenzColor
import at.hannibal2.skyhanni.utils.LorenzVec
import at.hannibal2.skyhanni.utils.SkyBlockUtils
import java.awt.Color

object CrossIslandNavigation {

    data class NavigationGroup(
        val sourceName: String,
        val island: IslandType,
        val nodes: List<GraphNode>,
    )

    private val defaultColor get() = LorenzColor.DARK_PURPLE.toColor()
    private var navigationSequence = 0
    private var navigationActive = false

    val currentlyNavigating get() = navigationActive

    fun cancel(): Boolean {
        val wasActive = navigationActive
        navigationSequence++
        navigationActive = false
        NavigateAllApi.handleStop()
        WarpApi.cancelScheduledWarp()
        return wasActive
    }

    /**
     * Navigate to a position on a specific island, offering a warp when needed.
     */
    fun navigateTo(
        island: IslandType,
        position: LorenzVec,
        label: String = "Target",
        nodeName: String? = null,
        sourceName: String? = null,
        color: Color = defaultColor,
        condition: () -> Boolean = { true },
        onFinish: () -> Unit = {},
    ) {
        cancel()
        val sequence = ++navigationSequence
        navigationActive = true
        if (!needsWarp(island, sourceName)) {
            startNavigation(sequence, position, label, nodeName, sourceName, color, condition, onFinish)
            return
        }

        WarpApi.sendWarpMessage(
            position = position,
            island = island,
            expectedGraphSourceName = sourceName,
            onWarp = {
                if (sequence == navigationSequence) {
                    startNavigation(sequence, position, label, nodeName, sourceName, color, condition, onFinish)
                }
            },
            onFail = {
                if (sequence == navigationSequence) {
                    navigationActive = false
                    ChatUtils.chat("§7Could not find a working warp to §a${island.displayName}§7.")
                }
            },
        )
    }

    /**
     * Navigate through each island's route in sequence, warping between islands.
     */
    fun navigateAll(
        groups: List<NavigationGroup>,
        targetName: String,
        color: Color = defaultColor,
        onFinish: () -> Unit = {},
    ) {
        cancel()
        if (groups.isEmpty() || groups.all { it.nodes.isEmpty() }) {
            ChatUtils.userError("There are no navigation targets.")
            return
        }

        val sequence = ++navigationSequence
        navigationActive = true
        val currentState = IslandGraphs.currentGraphSnapshot
        val currentIsland = currentState?.island ?: SkyBlockUtils.currentIsland
        val route = groups
            .filter { it.nodes.isNotEmpty() }
            .sortedBy {
                when {
                    it.island != currentIsland -> 2
                    it.sourceName == currentState?.sourceName -> 0
                    else -> 1
                }
            }

        fun startGroup(index: Int) {
            if (sequence != navigationSequence) return
            val group = route.getOrNull(index) ?: run {
                onFinish()
                cancel()
                return
            }

            val onIslandReady = {
                if (sequence == navigationSequence) {
                    val currentGraph = IslandGraphs.currentGraphSnapshot
                    if (
                        currentGraph == null ||
                        group.sourceName != currentGraph.sourceName ||
                        group.island != currentGraph.island
                    ) {
                        ChatUtils.userError("Could not load navigation graph for ${group.sourceName}.")
                        cancel()
                    } else {
                        NavigateAllApi.navigateAll(
                            nodes = group.nodes,
                            targetName = targetName,
                            color = color,
                            onFinish = { startGroup(index + 1) },
                            continueNavigationCondition = NavigationCondition.None,
                            condition = { true },
                        )
                    }
                }
            }

            if (!needsWarp(group.island, group.sourceName)) {
                onIslandReady()
            } else {
                val warpOffered = WarpApi.sendWarpMessage(
                    position = group.nodes.first().position,
                    island = group.island,
                    expectedGraphSourceName = group.sourceName,
                    onWarp = onIslandReady,
                    onFail = {
                        if (sequence == navigationSequence) {
                            ChatUtils.chat("§7Could not find a working warp to §a${group.island.displayName}§7.")
                            cancel()
                        }
                    },
                )
                if (warpOffered) sendCancelMessage()
            }
        }

        startGroup(0)
    }

    private fun needsWarp(island: IslandType, sourceName: String?): Boolean {
        val currentGraph = IslandGraphs.currentGraphSnapshot
        val currentIsland = currentGraph?.island ?: SkyBlockUtils.currentIsland
        return currentIsland != island ||
            (sourceName != null && sourceName != currentGraph?.sourceName)
    }

    private fun sendCancelMessage() {
        ChatUtils.clickableChat(
            "§7Click §e§lHERE§r §7to stop navigating.",
            onClick = { IslandGraphs.manualCancel() },
            hover = "§eClick to stop navigation.",
            oneTimeClick = true,
            replaceSameMessage = true,
        )
    }

    private fun startNavigation(
        sequence: Int,
        position: LorenzVec,
        label: String,
        nodeName: String?,
        sourceName: String?,
        color: Color,
        condition: () -> Boolean,
        onFinish: () -> Unit,
    ) {
        val currentGraph = IslandGraphs.currentGraphSnapshot ?: run {
            navigationActive = false
            return
        }
        val graph = currentGraph.graph
        if (sourceName != null && sourceName != currentGraph.sourceName) {
            navigationActive = false
            ChatUtils.userError("Could not load navigation graph for $sourceName.")
            return
        }
        val navigationNodes = graph.filter { node ->
            node.tags.any { it in NavigationHelper.allowedSingleNavigationTags }
        }
        val namedNode = nodeName?.let { name ->
            navigationNodes
                .filter { it.name.equals(name, ignoreCase = true) }
                .minByOrNull { it.position.distanceSq(position) }
        }
        val node = namedNode ?: graph.getNearestNode(position)

        node.pathFind(
            label = label,
            color = color,
            condition = condition,
            onFound = {
                if (sequence == navigationSequence) {
                    navigationActive = false
                    onFinish()
                }
            },
        )
    }
}
