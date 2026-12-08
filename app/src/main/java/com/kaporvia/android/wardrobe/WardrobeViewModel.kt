package com.kaporvia.android.wardrobe

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.kaporvia.android.R
import com.kaporvia.android.auth.AuthRepository
import com.kaporvia.android.data.*
import com.kaporvia.android.data.local.*
import com.kaporvia.android.data.photo.PhotoChange
import com.kaporvia.android.data.sync.WardrobeWork
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class WardrobeState(
    val owner: String? = null,
    val loading: Boolean = true,
    val items: List<ClothingItemEntity> = emptyList(),
    val categories: List<ClothingCategoryEntity> = emptyList(),
    val pending: Int = 0,
    val work: List<WorkInfo> = emptyList(),
    val busy: Boolean = false,
    val error: Int? = null,
    val filter: WardrobeFilter = WardrobeFilter(),
    val collections: List<CollectionEntity> = emptyList(),
    val memberships: List<CollectionItemEntity> = emptyList(),
    val outfits: List<OutfitEntity> = emptyList(),
    val outfitItems: List<OutfitItemEntity> = emptyList(),
    val studio: StudioState = StudioState(),
    val plans: List<CalendarPlanEntity> = emptyList(),
    val packingLists: List<PackingListEntity> = emptyList(),
    val packingItems: List<PackingItemEntity> = emptyList()
)

internal class WardrobeViewModel(app: Application) : AndroidViewModel(app) {
    private val auth = AuthRepository.get(app)
    private val mutable = MutableStateFlow(WardrobeState())
    val state = mutable.asStateFlow()
    private var observeJob: Job? = null
    private var actionJob: Job? = null

    fun bind(owner: String?) {
        if (mutable.value.owner == owner) return
        observeJob?.cancel()
        actionJob?.cancel()
        mutable.value = WardrobeState(owner = owner)
        if (owner == null) return
        observeJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                val repository = WardrobeRepository.open(getApplication(), owner)
                try {
                    val manager = WorkManager.getInstance(getApplication())
                    val workInfo = combine(manager.getWorkInfosForUniqueWorkFlow(WardrobeWork.name(owner)),
                        manager.getWorkInfosForUniqueWorkFlow(WardrobeWork.periodic(owner))) { immediate, periodic ->
                        // Include running periodic work without presenting an idle recurring job as a queued edit.
                        immediate + periodic.filter { it.state == WorkInfo.State.RUNNING }
                    }
                    val wardrobeData = combine(repository.items, repository.categories, repository.pendingCount, workInfo) { items, categories, pending, work ->
                        WardrobeState(owner, false, items, categories, pending, work)
                    }
                    val collectionData = combine(wardrobeData, repository.collections, repository.memberships) { data, collections, memberships ->
                        data.copy(collections = collections, memberships = memberships)
                    }
                    combine(collectionData, repository.outfits, repository.outfitItems) { data, outfits, links ->
                        data.copy(outfits = outfits, outfitItems = links)
                    }.combine(repository.plans) { data,plans -> data.copy(plans=plans) }
                    .combine(repository.packingLists) { data, trips -> data.copy(packingLists=trips) }
                    .combine(repository.packingItems) { data, entries -> data.copy(packingItems=entries) }.collect { next ->
                        mutable.update { old -> if (old.owner == owner) next.copy(busy = old.busy, error = old.error, filter = old.filter, studio = old.studio) else old }
                    }
                } finally { repository.close() }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                mutable.update { if (it.owner == owner) it.copy(loading = false, error = R.string.wardrobe_load_error) else it }
            }
        }
    }

    fun filter(owner: String, change: (WardrobeFilter) -> WardrobeFilter) {
        mutable.update { if (it.owner == owner) it.copy(filter = change(it.filter)) else it }
    }
    fun clearError() { mutable.update { it.copy(error = null) } }
    fun sync(owner: String) {
        if (mutable.value.owner == owner) WardrobeWork.enqueue(getApplication(), owner)
    }
    private fun message(e: Exception): Int = when (e) {
        is WardrobeFailure -> when(e.issue) {
            WardrobeIssue.INVALID_NAME -> R.string.wardrobe_invalid_name
            WardrobeIssue.INVALID_COLOR -> R.string.wardrobe_invalid_color
            WardrobeIssue.DUPLICATE_CATEGORY -> R.string.wardrobe_duplicate_category
            WardrobeIssue.CATEGORY_MISSING -> R.string.wardrobe_category_missing
            WardrobeIssue.ITEM_MISSING -> R.string.wardrobe_item_missing
            WardrobeIssue.STALE_ITEM -> R.string.wardrobe_stale_item
            WardrobeIssue.STALE_CATEGORY -> R.string.wardrobe_stale_category
            WardrobeIssue.CATEGORY_IN_USE -> R.string.wardrobe_category_in_use
            WardrobeIssue.DUPLICATE_COLLECTION -> R.string.collection_duplicate
            WardrobeIssue.COLLECTION_MISSING -> R.string.collection_missing
            WardrobeIssue.STALE_COLLECTION -> R.string.collection_stale
            WardrobeIssue.INVALID_OUTFIT -> R.string.studio_invalid
            WardrobeIssue.OUTFIT_MISSING -> R.string.studio_missing
            WardrobeIssue.STALE_OUTFIT -> R.string.studio_stale
            WardrobeIssue.PLAN_MISSING -> R.string.planner_missing
            WardrobeIssue.STALE_PLAN -> R.string.planner_stale
            WardrobeIssue.PLAN_DATE_USED -> R.string.planner_date_used
            WardrobeIssue.INVALID_TRIP_DATE -> R.string.packing_date_error
            WardrobeIssue.PACKING_MISSING -> R.string.packing_missing
            WardrobeIssue.PACKING_STALE -> R.string.packing_stale
            else -> R.string.wardrobe_invalid_field
        }
        else -> R.string.generic_error
    }
    // The owner comes from the authenticated view-model, never from a form or editable field.
    private fun mutate(owner: String, operation: suspend (WardrobeRepository) -> Unit, result: (Int?) -> Unit) {
        if (mutable.value.owner != owner || mutable.value.busy) { result(R.string.wardrobe_access_required); return }
        mutable.update { it.copy(busy = true) }
        actionJob = viewModelScope.launch {
            var failure: Int? = null
            try {
                if (!auth.localAccess(owner)) failure = R.string.wardrobe_access_required
                else withContext(Dispatchers.IO) {
                    WardrobeRepository.open(getApplication(), owner).use { operation(it) }
                    // Schedule even when disconnected; cloud refresh also reconciles this state.
                    runCatching { com.kaporvia.android.planner.ReminderWork.enqueueReconcile(getApplication(),owner) }
                    // Do not cancel the job that might be uploading this record already.
                    // A successful local write is not a failure if scheduling is temporarily unavailable.
                    runCatching { WardrobeWork.enqueue(getApplication(), owner) }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { failure = message(e) }
            finally { mutable.update { if (it.owner == owner) it.copy(busy = false) else it } }
            if (mutable.value.owner == owner) result(failure)
        }
    }
    fun save(owner: String, item: ClothingItemEntity?, draft: ClothingDraft, change: PhotoChange = PhotoChange.Keep, result: (Int?) -> Unit) = mutate(owner, { repo ->
        if (item == null) repo.createItem(draft,change) else repo.updateItem(item.id, draft, item,change)
    }, result)
    fun category(owner: String, name: String, slot: String, result: (Int?) -> Unit) = mutate(owner, { repo -> repo.createCategory(name, slot) }, result)
    fun updateCategory(owner: String, category: ClothingCategoryEntity, name: String, slot: String, result: (Int?) -> Unit) = mutate(owner, { repo ->
        repo.updateCategory(category.id, name, slot, category)
    }, result)
    fun deleteCategory(owner: String, category: ClothingCategoryEntity, result: (Int?) -> Unit) = mutate(owner, { repo ->
        repo.deleteCategory(category.id, category)
    }, result)
    fun saveCollection(owner: String, expected: CollectionSnapshot?, draft: CollectionDraft, result: (Int?) -> Unit) = mutate(owner, { repo ->
        repo.saveCollection(expected, draft)
    }, result)
    fun deleteCollection(owner: String, expected: CollectionSnapshot, result: (Int?) -> Unit) = mutate(owner, { repo ->
        repo.deleteCollection(expected)
    }, result)
    fun editStudio(owner: String, change: (StudioState) -> StudioState) {
        mutable.update { if (it.owner==owner && !it.busy && !it.loading) it.copy(studio=change(it.studio)) else it }
    }
    fun openStudio(owner: String, snapshot: OutfitSnapshot?) {
        mutable.update { data ->
            if (data.owner!=owner || data.busy || data.loading || (snapshot!=null && snapshot.outfit.userId!=owner)) data
            else data.copy(studio=if (snapshot==null) StudioState() else StudioState(OutfitRules.open(snapshot,data.items),snapshot))
        }
    }
    fun saveStudio(owner: String,result: (Int?) -> Unit) {
        val studio=mutable.value.studio
        mutate(owner,{ repo -> repo.saveOutfit(studio.expected,studio.draft) }) { failure ->
            if (failure==null) openStudio(owner,null)
            result(failure)
        }
    }
    fun deleteStudio(owner: String,expected: OutfitSnapshot,result: (Int?) -> Unit) {
        mutate(owner,{ repo -> repo.deleteOutfit(expected) }) { failure ->
            if (failure==null) openStudio(owner,null)
            result(failure)
        }
    }
    fun saveOutfitFeedback(owner: String,expected: OutfitEntity,feedback: OutfitFeedback,result: (Int?) -> Unit) {
        mutate(owner,{ repo -> repo.saveOutfitFeedback(expected,feedback) },result)
    }
    // Deleting from the library must not discard an unrelated in-progress composition.
    fun deleteSavedOutfit(owner: String,expected: OutfitSnapshot,result: (Int?) -> Unit) {
        mutate(owner,{ repo -> repo.deleteOutfit(expected) }) { failure ->
            if(failure==null && mutable.value.studio.expected?.outfit?.id==expected.outfit.id) openStudio(owner,null)
            result(failure)
        }
    }
    fun savePlan(owner:String,expected:CalendarPlanEntity?,draft:PlanDraft,result:(Int?)->Unit)=mutate(owner,{ it.savePlan(expected,draft) },result)
    fun deletePlan(owner:String,expected:CalendarPlanEntity,result:(Int?)->Unit)=mutate(owner,{ it.deletePlan(expected) },result)
    fun savePackingList(owner: String, expected: PackingListEntity?, draft: PackingDraft, result: (Int?) -> Unit) = mutate(owner, { it.savePackingList(expected, draft) }, result)
    fun addPackingItems(owner: String, tripId: String, ids: Set<String>, result: (Int?) -> Unit) = mutate(owner, { it.addPackingItems(tripId, ids) }, result)
    fun setPacked(owner: String, expected: PackingItemEntity, packed: Boolean, result: (Int?) -> Unit) = mutate(owner, { it.setPacked(expected, packed) }, result)
    fun removePackingItem(owner: String, expected: PackingItemEntity, result: (Int?) -> Unit) = mutate(owner, { it.removePackingItem(expected) }, result)
    fun deletePackingList(owner: String, expected: PackingListEntity, result: (Int?) -> Unit) = mutate(owner, { it.deletePackingList(expected) }, result)
    fun delete(owner: String, item: ClothingItemEntity, result: (Int?) -> Unit) = mutate(owner, { repo -> repo.deleteItem(item.id, item) }, result)
}
