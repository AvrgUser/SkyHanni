package at.hannibal2.skyhanni.features.misc.pathfind

import at.hannibal2.skyhanni.SkyHanniMod
import at.hannibal2.skyhanni.SkyHanniMod.launch
import at.hannibal2.skyhanni.api.event.HandleEvent
import at.hannibal2.skyhanni.config.commands.CommandRegistrationEvent
import at.hannibal2.skyhanni.config.commands.brigadier.BrigadierArguments
import at.hannibal2.skyhanni.config.commands.brigadier.BrigadierUtils
import at.hannibal2.skyhanni.config.commands.brigadier.arguments.LorenzVecArgumentType
import at.hannibal2.skyhanni.data.IslandGraphs
import at.hannibal2.skyhanni.data.IslandGraphs.pathFind
import at.hannibal2.skyhanni.data.model.graph.GraphNode
import at.hannibal2.skyhanni.data.model.graph.GraphNodeTag
import at.hannibal2.skyhanni.data.repo.RepoError
import at.hannibal2.skyhanni.features.misc.pathfind.NavigationGraphIndex.IslandGraphData
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule
import at.hannibal2.skyhanni.utils.ChatUtils
import at.hannibal2.skyhanni.utils.GraphUtils
import at.hannibal2.skyhanni.utils.NumberUtil.roundTo
import at.hannibal2.skyhanni.utils.SkyBlockUtils
import at.hannibal2.skyhanni.utils.SkyHanniLogger
import at.hannibal2.skyhanni.utils.StringUtils.removeColor
import at.hannibal2.skyhanni.utils.chat.TextHelper
import at.hannibal2.skyhanni.utils.chat.TextHelper.asComponent
import at.hannibal2.skyhanni.utils.chat.TextHelper.onClick
import at.hannibal2.skyhanni.utils.chat.TextHelper.send
import at.hannibal2.skyhanni.utils.compat.hover
import at.hannibal2.skyhanni.utils.coroutines.CoroutineSettings
import kotlinx.coroutines.CancellationException

@SkyHanniModule
object NavigationHelper {
    private val config get() = SkyHanniMod.feature.misc.navigation

    private val messageId = ChatUtils.getUniqueMessageId()

    private val commandCoroutine = CoroutineSettings("shnavigate command", withIOContext = true)

    val allowedSingleNavigationTags = setOf(
        GraphNodeTag.NPC,
        GraphNodeTag.AREA,
        GraphNodeTag.SMALL_AREA,
        GraphNodeTag.POI,
        GraphNodeTag.SLAYER,
        GraphNodeTag.GRIND_MOBS,
        GraphNodeTag.GRIND_ORES,
        GraphNodeTag.GRIND_CROPS,
        GraphNodeTag.CRIMSON_MINIBOSS,
    )

    private data class NavigationLocation(
        val graph: IslandGraphData,
        val node: GraphNode,
        val tag: GraphNodeTag,
        val distance: Double?,
        val isCurrentGraph: Boolean,
        val isCurrentIsland: Boolean,
    ) {
        val cleanName get() = node.cleanName.orEmpty()
        val sourceDisplayName get() = if (graph.sourceName == "GLACITE_TUNNELS") {
            "Glacite Tunnels"
        } else {
            graph.island.displayName
        }
        val label get() = "$cleanName §7(${tag.displayName}§7, $sourceDisplayName§7)"
    }

    private fun doCommandAsync(searchTerm: String, allowInstant: Boolean = true) {
        commandCoroutine.launch {
            runCommand(searchTerm, allowInstant)
        }
    }

    /**
     * Starts cross-island navigation to an NPC by name for integrations.
     * Prefers a matching NPC on the current graph and reports ambiguity otherwise.
     */
    fun navigateToNpc(name: String) {
        commandCoroutine.launch {
            val searchName = name.trim().removeColor()
            val graphs = loadNavigationGraphs() ?: return@launch
            val matches = calculateLocations(searchName.lowercase(), graphs)
                .filter { it.tag == GraphNodeTag.NPC && it.cleanName.equals(searchName, ignoreCase = true) }

            if (matches.isEmpty()) {
                ChatUtils.userError("NPC §a'$searchName' §ccould not be found.")
                return@launch
            }

            val target = matches.firstOrNull { it.isCurrentGraph } ?: matches.singleOrNull()
            if (target == null) {
                val islands = matches.map { it.sourceDisplayName }.distinct().joinToString(", ")
                ChatUtils.userError(
                    "NPC §a'$searchName' §cexists in multiple locations: $islands. " +
                        "Use §e/shnav $searchName §cto choose a destination."
                )
                return@launch
            }

            startNavigation(target)
            ChatUtils.chat("§7Started navigating to §r${target.label}§7.")
        }
    }

    private suspend fun runCommand(searchTerm: String, allowInstant: Boolean) {
        val graphs = loadNavigationGraphs() ?: return
        val locations = calculateLocations(searchTerm, graphs)

        val goBack = {
            CrossIslandNavigation.cancel()
            IslandGraphs.stopNavigation()
            doCommandAsync(searchTerm, allowInstant = false)
        }
        val title = if (searchTerm.isBlank()) {
            "SkyHanni Navigation Locations"
        } else {
            "SkyHanni Navigation Locations Matching: \"$searchTerm\""
        }

        if (allowInstant && config.allowInstantNavigation) {
            val exactMatches = locations.filter { it.cleanName.equals(searchTerm, ignoreCase = true) }
            val target = exactMatches.firstOrNull { it.isCurrentGraph }
                ?: exactMatches.singleOrNull()
                ?: locations.takeIf { it.size == 1 }?.first()

            if (target != null) {
                startNavigation(target)
                val message = if (exactMatches.isNotEmpty()) {
                    "§7Exact match found, navigating to §r${target.label}"
                } else {
                    "§7Only one location found, navigating to §r${target.label}"
                }
                sendNavigateMessageWithContent(message, goBack)
                return
            }
        }

        TextHelper.displayPaginatedList(
            title,
            locations,
            chatLineId = messageId,
            emptyMessage = "No locations found.",
        ) { location ->
            val component = when (val distance = location.distance) {
                null -> "${location.label} §e(warp to ${location.sourceDisplayName})".asComponent()
                else -> "${location.label} §e${distance.roundTo(1)}".asComponent()
            }
            component.onClick {
                startNavigation(location)
                sendNavigateMessage(location.label, goBack)
            }
            val distanceText = location.distance?.let { "§7Distance: §e${it.roundTo(1)} blocks" }
                ?: "§7Island: §e${location.sourceDisplayName}"
            val hoverText =
                "Name: ${location.cleanName}\n§7Type: §r${location.tag.displayName}\n$distanceText\n§eClick to start navigating!"
            component.hover = hoverText.asComponent()
            component
        }
    }

    private suspend fun loadNavigationGraphs(): List<IslandGraphData>? = try {
        NavigationGraphIndex.getAllGraphs()
    } catch (e: CancellationException) {
        throw e
    } catch (e: RepoError) {
        SkyHanniLogger.logger.error("Failed to load navigation graphs", e)
        ChatUtils.userError("Navigation graph data is missing or invalid.")
        null
    } catch (e: Exception) {
        SkyHanniLogger.logger.error("Failed to load navigation graphs", e)
        ChatUtils.userError("Could not load navigation locations.")
        null
    }

    private fun calculateLocations(
        searchTerm: String,
        graphs: List<IslandGraphData>,
    ): List<NavigationLocation> {
        val currentState = IslandGraphs.currentGraphSnapshot
        val currentGraph = currentState?.graph
        val closestNode = IslandGraphs.closestNode
        val shortestDistances = if (currentGraph != null && closestNode != null) {
            GraphUtils.findAllShortestDistances(closestNode).distances
        } else {
            emptyMap()
        }
        val locations = mutableMapOf<String, NavigationLocation>()

        for (islandGraph in graphs) {
            val isCurrentGraph = currentState != null &&
                islandGraph.sourceName == currentState.sourceName &&
                islandGraph.island == currentState.island
            val isCurrentIsland = islandGraph.island == (currentState?.island ?: SkyBlockUtils.currentIsland)
            val candidates = islandGraph.graph.asSequence()
                .filter { it.enabled }
                .mapNotNull { node ->
                    val name = node.cleanName ?: return@mapNotNull null
                    if (name == AreaNode.NO_AREA) return@mapNotNull null
                    if (isCurrentGraph && name == SkyBlockUtils.graphArea) return@mapNotNull null
                    if (!name.lowercase().contains(searchTerm)) return@mapNotNull null
                    node
                }
            for (node in candidates) {
                val tags = node.tags.filter { it in allowedSingleNavigationTags }
                if (tags.isEmpty()) continue
                if (tags.size != 1) {
                    SkyHanniLogger.logger.warn(
                        "found node with invalid amount of tags: ${node.name} (${tags.map { it.cleanName }})"
                    )
                }
                val location = NavigationLocation(
                    graph = islandGraph,
                    node = node,
                    tag = tags.first(),
                    distance = if (isCurrentGraph) shortestDistances[node] ?: 0.0 else null,
                    isCurrentGraph = isCurrentGraph,
                    isCurrentIsland = isCurrentIsland,
                )
                locations.merge(location.label, location) { existing, candidate ->
                    if (candidate.isCurrentGraph) candidate else existing
                }
            }
        }

        return locations.values.sortedWith(
            compareBy<NavigationLocation> { if (it.isCurrentIsland) 0 else 1 }
                .thenBy { it.distance ?: Double.MAX_VALUE }
                .thenBy { it.label },
        )
    }

    private fun startNavigation(location: NavigationLocation) {
        CrossIslandNavigation.navigateTo(
            island = location.graph.island,
            position = location.node.position,
            label = location.label,
            nodeName = location.node.name,
            sourceName = location.graph.sourceName,
            color = location.tag.color.toColor(),
        )
    }

    private fun sendNavigateMessageWithContent(content: String, goBack: () -> Unit) {
        content.asComponent().send(messageId)
        ChatUtils.clickableChat(
            "§7Click §e§lHERE§r §7to stop navigating and return to the search results.",
            onClick = goBack,
            hover = "§eClick to stop navigation and return to the previous search results.",
            oneTimeClick = true,
        )
    }

    private fun sendNavigateMessage(name: String, goBack: () -> Unit) =
        sendNavigateMessageWithContent("§7Started navigating to §r$name§7. ", goBack)

    @HandleEvent
    private fun onCommandRegistration(event: CommandRegistrationEvent) {
        event.registerBrigadier("shnavigate") {
            description = "Use the path finder to go to a specific location"
            aliases = listOf("shnav")
            argCallback("coords", LorenzVecArgumentType.double()) { location ->
                CrossIslandNavigation.cancel()
                pathFind(location, "Custom Goal", condition = { true })
                ChatUtils.chat("Started Navigating to custom goal at §f${location.toLocalFormat()}", messageId = messageId)
            }
            argCallback("search", BrigadierArguments.greedyString(), BrigadierUtils.dynamicSuggestionProvider { getNames() }) {
                doCommandAsync(it.lowercase().removeColor())
            }
            literalCallback("stop") {
                IslandGraphs.manualCancel()
            }
            simpleCallback {
                doCommandAsync("")
            }
        }
    }

    private fun getNames(): List<String> {
        val graphs = NavigationGraphIndex.getCachedGraphs()
        val currentState = IslandGraphs.currentGraphSnapshot
        return graphs.flatMap { graph ->
            graph.graph.asSequence()
                .filter { node ->
                    node.enabled && node.isValidNavigationNode(
                        graph.sourceName == currentState?.sourceName &&
                            graph.island == currentState.island,
                    )
                }
                .mapNotNull { it.cleanName }
                .toList()
        }.distinct()
    }

    private fun GraphNode.isValidNavigationNode(isCurrentGraph: Boolean): Boolean {
        val name = cleanName ?: return false
        if (name == AreaNode.NO_AREA) return false
        if (name == SkyBlockUtils.graphArea && isCurrentGraph) return false
        return tags.any { it in allowedSingleNavigationTags }
    }
}
