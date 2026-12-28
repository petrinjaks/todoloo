package app.todoloo.data

import androidx.room.withTransaction
import app.todoloo.domain.ListRepository
import app.todoloo.domain.ListSummary
import app.todoloo.domain.TaskList
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** [ListRepository] on the Room database. */
class RoomListRepository(private val db: TodolooDatabase) : ListRepository {

    private val lists = db.lists()

    override fun observeLists(): Flow<List<ListSummary>> =
        lists.observeWithCounts()
            .map { rows -> rows.map { ListSummary(it.list.toDomain(), it.openCount) } }
            .distinctUntilChanged()

    override fun observeListsOnly(): Flow<List<TaskList>> =
        lists.observeAll().map { rows -> rows.map { it.toDomain() } }.distinctUntilChanged()

    override suspend fun getLists(): List<TaskList> = lists.all().map { it.toDomain() }

    override suspend fun create(name: String): Long {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "A list needs a name" }
        return db.withTransaction {
            val position = (lists.maxPosition() ?: 0) + 1
            lists.insert(ListEntity(name = clean, position = position, colour = TaskList.nextColour(lists.colours())))
        }
    }

    override suspend fun rename(listId: Long, name: String) {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "A list needs a name" }
        lists.rename(listId, clean)
    }

    override suspend fun setColour(listId: Long, colour: Int) {
        require(colour in 0 until TaskList.COLOUR_COUNT) { "There is no list colour $colour" }
        lists.setColour(listId, colour)
    }

    override suspend fun delete(listId: Long) {
        require(listId != TaskList.HOME_ID) { "Home cannot be deleted" }
        db.withTransaction {
            db.tasks().moveAll(fromListId = listId, toListId = TaskList.HOME_ID)
            lists.delete(listId)
        }
    }
}
