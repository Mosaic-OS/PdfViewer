package app.grapheneos.pdfviewer.outline

import android.util.JsonReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import java.io.StringReader

data class OutlineNode(
    val id: Int,
    val title: String,
    val pageNumber: Int,
    val children: List<OutlineNode>
) {
    companion object {
        private const val KEY_TITLE = "t"
        private const val KEY_PAGE_NUMBER = "p"
        private const val KEY_CHILDREN = "c"

        // Cap outline nesting so a pathologically deep (untrusted) PDF outline can't
        // overflow the parse stack. Deeper children are skipped rather than recursed.
        private const val MAX_OUTLINE_DEPTH = 128

        data class IdTracker(private var currentId: Int = 0) {
            fun getAndIncrement(): Int {
                currentId++
                return currentId - 1
            }
        }

        suspend fun parse(input: String): List<OutlineNode> {
            val idTracker = IdTracker()

            StringReader(input).use { sr ->
                JsonReader(sr).use { reader ->
                    return coroutineScope { parseOutlineArray(reader, idTracker, 0) }
                }
            }
        }

        private fun CoroutineScope.parseOutlineArray(
            reader: JsonReader,
            idTracker: IdTracker,
            depth: Int
        ): List<OutlineNode> = with(reader) {
            val topLevelNodes = arrayListOf<OutlineNode>()
            beginArray()
            while (hasNext() && isActive) {
                topLevelNodes.add(parseOutlineObject(this, idTracker, depth))
            }
            endArray()
            topLevelNodes
        }

        private fun CoroutineScope.parseOutlineObject(
            reader: JsonReader,
            id: IdTracker,
            depth: Int
        ): OutlineNode = with(reader) {
            var title = ""
            var pageNumber = -1
            var children = emptyList<OutlineNode>()

            beginObject()
            while (hasNext() && isActive) {
                when (nextName()) {
                    KEY_TITLE -> title = reader.nextString()
                    KEY_PAGE_NUMBER -> pageNumber = reader.nextInt()
                    KEY_CHILDREN ->
                        children = if (depth < MAX_OUTLINE_DEPTH) {
                            parseOutlineArray(reader, id, depth + 1)
                        } else {
                            // Too deep: skip the remaining subtree iteratively
                            // (JsonReader.skipValue does not recurse on the call stack)
                            // and drop these children.
                            reader.skipValue()
                            emptyList()
                        }
                    else -> reader.skipValue()
                }
            }
            endObject()

            OutlineNode(id.getAndIncrement(), title, pageNumber, children)
        }
    }
}
