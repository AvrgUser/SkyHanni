package at.hannibal2.skyhanni.features.misc.pathfind

import at.hannibal2.skyhanni.api.event.HandleEvent
import at.hannibal2.skyhanni.data.IslandGraphs
import at.hannibal2.skyhanni.data.IslandType
import at.hannibal2.skyhanni.data.IslandTypeTag
import at.hannibal2.skyhanni.data.model.graph.Graph
import at.hannibal2.skyhanni.data.model.graph.GraphNode
import at.hannibal2.skyhanni.data.model.graph.GraphNodeTag
import at.hannibal2.skyhanni.data.repo.SkyHanniRepoManager
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule
import at.hannibal2.skyhanni.utils.LorenzVec
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@SkyHanniModule
object NavigationGraphIndex {

    data class IslandGraphData(
        val sourceName: String,
        val island: IslandType,
        val graph: Graph,
    )

    data class NpcLocation(
        val graphName: String,
        val island: IslandType,
        val name: String,
        val position: LorenzVec,
    )

    private data class GraphSource(val name: String, val island: IslandType)

    private val islandsWithoutGraphs = setOf(IslandType.DARK_AUCTION)

    private val loadMutex = Mutex()
    @Volatile
    private var cachedGraphs: List<IslandGraphData>? = null
    @Volatile
    private var repoGeneration = 0
    private val cachedIndividualGraphs = ConcurrentHashMap<String, Graph>()

    @HandleEvent
    private fun onRepoReload() {
        repoGeneration++
        cachedGraphs = null
        cachedIndividualGraphs.clear()
    }

    suspend fun getAllGraphs(): List<IslandGraphData> {
        while (true) {
            val generation = repoGeneration
            val graphs = loadMutex.withLock {
                cachedGraphs ?: graphSources().map { source ->
                    IslandGraphData(
                        sourceName = source.name,
                        island = source.island,
                        graph = loadGraph(source.name, generation),
                    )
                }.also {
                    if (generation == repoGeneration) cachedGraphs = it
                }
            }
            if (generation == repoGeneration) return graphs.withCurrentGraph()
        }
    }

    suspend fun getGraph(sourceName: String): Graph {
        while (true) {
            val generation = repoGeneration
            val graph = loadMutex.withLock { loadGraph(sourceName, generation) }
            if (generation == repoGeneration) return graph
        }
    }

    fun getCachedGraphs(): List<IslandGraphData> = cachedGraphs.orEmpty().withCurrentGraph()

    suspend fun getAllNpcLocations(): List<NpcLocation> =
        getAllGraphs().flatMap { source ->
            source.graph.mapNotNull { node ->
                if (!node.hasTag(GraphNodeTag.NPC)) return@mapNotNull null
                val name = node.name ?: error("NPC node has no name in ${source.sourceName} at ${node.position}")
                NpcLocation(source.sourceName, source.island, name, node.position)
            }
        }

    private fun List<IslandGraphData>.withCurrentGraph(): List<IslandGraphData> {
        val currentState = IslandGraphs.currentGraphSnapshot ?: return this
        val currentSource = currentState.sourceName ?: return this
        val currentGraph = currentState.graph.snapshot()
        val replaced = map { graph ->
            if (graph.sourceName == currentSource && graph.island == currentState.island) {
                graph.copy(graph = currentGraph)
            } else {
                graph
            }
        }
        return replaced.takeIf {
            it.any { graph -> graph.sourceName == currentSource && graph.island == currentState.island }
        } ?: (replaced + IslandGraphData(currentSource, currentState.island, currentGraph))
    }

    private fun Graph.snapshot(): Graph {
        val copies = associateWith { node ->
            GraphNode(
                id = node.id,
                position = node.position,
                name = node.name,
                tagNames = node.tagNames,
                extraWeight = node.extraWeight,
                route = node.route,
                routeIndex = node.routeIndex,
                initiallyEnabled = node.enabled,
            )
        }
        copies.forEach { [source, copy] ->
            copy.neighbors = source.neighbors.mapKeys { [neighbor, _] -> copies.getValue(neighbor) }
        }
        return Graph(map { copies.getValue(it) })
    }

    private suspend fun loadGraph(sourceName: String, generation: Int): Graph {
        cachedIndividualGraphs[sourceName]?.let { return it }
        val graph = SkyHanniRepoManager.getRepoDataAsync<Graph>(
            "constants/island_graphs",
            sourceName,
            gson = Graph.gson,
        )
        if (generation == repoGeneration) cachedIndividualGraphs[sourceName] = graph
        return graph
    }

    private fun graphSources(): List<GraphSource> = buildList {
        IslandType.entries
            .filter {
                it.isValidIsland() &&
                    it.apiName != null &&
                    !IslandGraphs.isGraphIgnored(it) &&
                    it !in islandsWithoutGraphs &&
                    it !in IslandTypeTag.NO_FIXED_NPC_LOCATIONS
            }
            .forEach { add(GraphSource(it.name, it)) }
        if (!IslandGraphs.isGraphIgnored(IslandType.DWARVEN_MINES)) {
            add(GraphSource("GLACITE_TUNNELS", IslandType.DWARVEN_MINES))
        }
    }
}
