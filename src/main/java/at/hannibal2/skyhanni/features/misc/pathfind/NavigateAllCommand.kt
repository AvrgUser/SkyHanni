package at.hannibal2.skyhanni.features.misc.pathfind

import at.hannibal2.skyhanni.SkyHanniMod.launch
import at.hannibal2.skyhanni.api.event.HandleEvent
import at.hannibal2.skyhanni.config.commands.CommandRegistrationEvent
import at.hannibal2.skyhanni.config.commands.brigadier.BrigadierArguments
import at.hannibal2.skyhanni.config.commands.brigadier.BrigadierUtils
import at.hannibal2.skyhanni.data.IslandGraphs
import at.hannibal2.skyhanni.data.model.graph.GraphNodeTag
import at.hannibal2.skyhanni.data.repo.RepoError
import at.hannibal2.skyhanni.features.misc.pathfind.CrossIslandNavigation.NavigationGroup
import at.hannibal2.skyhanni.features.misc.pathfind.NavigationGraphIndex.IslandGraphData
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule
import at.hannibal2.skyhanni.utils.ChatUtils
import at.hannibal2.skyhanni.utils.LorenzColor
import at.hannibal2.skyhanni.utils.SkyHanniLogger
import at.hannibal2.skyhanni.utils.StringUtils
import at.hannibal2.skyhanni.utils.coroutines.CoroutineSettings
import kotlinx.coroutines.CancellationException

@SkyHanniModule
object NavigateAllCommand {

    private val commandCoroutine = CoroutineSettings("shnavigateall command", withIOContext = true)

    private val allowedMultiNavigationTags = setOf(
        GraphNodeTag.HOPPITY,
        GraphNodeTag.RIFT_EFFIGY,
        GraphNodeTag.RIFT_MONTEZUMA,
        GraphNodeTag.CRIMSON_MINIBOSS,
        GraphNodeTag.SPIDER_RELIC,
        GraphNodeTag.END_GOLEM,
        GraphNodeTag.FISHING_HOTSPOT,
        GraphNodeTag.FISHING_WORMHOLE,
        GraphNodeTag.FAIRY_SOUL,
        GraphNodeTag.HIDEONLEAF,
        GraphNodeTag.HIDEONSUN,
        GraphNodeTag.TREE_PROTECTION_ORDER,
        GraphNodeTag.HONEYHIVE,
        GraphNodeTag.SAFARI_BELL,
        GraphNodeTag.HIDEYHO_LOCATION,
        GraphNodeTag.PANGOLIN,
        GraphNodeTag.SANGER,
        GraphNodeTag.FLOOR_DROPS,
    )

    private data class NavigationTarget(
        val groups: List<NavigationGroup>,
        val targetName: String,
        val color: LorenzColor,
    ) {
        val nodeCount get() = groups.sumOf { it.nodes.size }
    }

    private fun startNavigation(input: String) {
        commandCoroutine.launch {
            val graphs = try {
                NavigationGraphIndex.getAllGraphs()
            } catch (e: CancellationException) {
                throw e
            } catch (e: RepoError) {
                SkyHanniLogger.logger.error("Failed to load navigation graphs", e)
                ChatUtils.userError("Navigation graph data is missing or invalid.")
                return@launch
            } catch (e: Exception) {
                SkyHanniLogger.logger.error("Failed to load navigation graphs", e)
                ChatUtils.userError("Could not load navigation locations.")
                return@launch
            }
            val target = resolveTarget(input, graphs) ?: run {
                ChatUtils.userError("$input §cis invalid for navigation.")
                return@launch
            }

            CrossIslandNavigation.navigateAll(
                groups = target.groups,
                targetName = target.targetName,
                color = target.color.toColor(),
                onFinish = {
                    ChatUtils.chat(
                        "Reached all ${StringUtils.pluralize(
                            target.nodeCount,
                            target.targetName,
                            withNumber = true,
                        )}§e."
                    )
                },
            )
        }
    }

    private fun resolveTarget(input: String, graphs: List<IslandGraphData>): NavigationTarget? {
        val matchingTag = getValidTags(graphs).firstOrNull { it.cleanName.matchesArgument(input) }
        if (matchingTag != null) {
            val groups = graphs.mapNotNull { source ->
                val nodes = source.graph
                    .getNodesWithTags(matchingTag)
                    .filter { it.enabled }
                nodes.takeIf { it.isNotEmpty() }?.let {
                    NavigationGroup(source.sourceName, source.island, it)
                }
            }
            return NavigationTarget(groups, matchingTag.displayName, matchingTag.color)
        }

        val routes = graphs.flatMap { source ->
            source.graph.getRoutes().mapNotNull { route ->
                val nodes = route.nodes.filter { it.enabled }
                if (!route.cleanName.matchesArgument(input) || nodes.isEmpty()) return@mapNotNull null
                Triple(source, route, nodes)
            }
        }
        if (routes.isEmpty()) return null

        val groups = routes.map { route ->
            NavigationGroup(route.first.sourceName, route.first.island, route.third)
        }
        val currentGraph = IslandGraphs.currentGraphSnapshot
        val preferredRoute = routes.firstOrNull {
            currentGraph != null &&
                it.first.island == currentGraph.island &&
                it.first.sourceName == currentGraph.sourceName
        } ?: routes.first()
        val route = preferredRoute.second
        return NavigationTarget(groups, route.displayName, route.color)
    }

    @HandleEvent
    private fun onCommandRegistration(event: CommandRegistrationEvent) {
        event.registerBrigadier("shnavigateall") {
            description = "Use the path finder to go to all locations of a type"
            aliases = listOf("shnavall")

            argCallback(
                "target",
                BrigadierArguments.greedyString(),
                BrigadierUtils.dynamicSuggestionProvider { getValidTargetNames() },
            ) { input ->
                startNavigation(input)
            }
            literalCallback("skip") {
                NavigateAllApi.handleSkip()
            }
            literalCallback("stop") {
                IslandGraphs.manualCancel()
            }
            literalCallback("undo") {
                NavigateAllApi.handleUndo()
            }
            simpleCallback {
                ChatUtils.userError("Usage: /shnavigateall <location type>")
            }
        }
    }

    private fun getValidTags(graphs: List<IslandGraphData>): List<GraphNodeTag> =
        graphs.flatMap { it.graph.getActiveNodeTags() }
            .distinct()
            .filter { it in allowedMultiNavigationTags }

    private fun getValidTargetNames(): List<String> {
        val graphs = NavigationGraphIndex.getCachedGraphs()
        val tags = getValidTags(graphs).map { it.cleanName }
        val routes = graphs.flatMap { it.graph.getRoutes().map { route -> route.cleanName } }
        return (tags + routes).distinct()
    }

    private fun String.matchesArgument(input: String): Boolean =
        trim().replace(" ", "_").equals(
            input.trim().replace(" ", "_"),
            ignoreCase = true,
        )
}
