package com.kaporvia.android.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kaporvia.android.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PackingMigrationTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun id() = UUID.randomUUID().toString()
    @Test fun upgradeActualExportedV5PreservesExistingRowsAndOutbox() = runBlocking {
        val context=instrumentation.targetContext; val owner=id(); val category=id(); val garment=id(); val outfit=id(); val plan=id()
        val name=WardrobeDatabase.databaseName(owner); val path=context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        try {
            val schema=instrumentation.context.assets.open("com.kaporvia.android.data.local.WardrobeDatabase/5.json").bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
            SQLiteDatabase.openOrCreateDatabase(path,null).use { old ->
                old.setForeignKeyConstraintsEnabled(true)
                val entities=schema.getJSONArray("entities")
                for(i in 0 until entities.length()) {
                    val entity=entities.getJSONObject(i); val table=entity.getString("tableName")
                    old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",table))
                    val indices=entity.optJSONArray("indices")
                    if(indices!=null) for(j in 0 until indices.length()) old.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",table))
                }
                val setup=schema.getJSONArray("setupQueries"); for(i in 0 until setup.length()) old.execSQL(setup.getString(i))
                old.execSQL("INSERT INTO clothing_categories(userId,id,name,slotKind) VALUES(?,?,?,?)", arrayOf(owner,category,"Tops","top"))
                old.execSQL("INSERT INTO clothing_items(userId,id,categoryId,name) VALUES(?,?,?,?)", arrayOf(owner,garment,category,"Original shirt"))
                old.execSQL("INSERT INTO outfits(userId,id,title) VALUES(?,?,?)", arrayOf(owner,outfit,"Original outfit"))
                old.execSQL("INSERT INTO calendar_plans(userId,id,outfitId,wearDate,reminderEnabled) VALUES(?,?,?,?,0)", arrayOf(owner,plan,outfit,"2026-12-20"))
                old.execSQL("INSERT INTO wardrobe_outbox(userId,recordKind,recordId,generation,queuedAt) VALUES(?,?,?,?,0)", arrayOf(owner,"plan",plan,id()))
                old.version=5
            }
            val db=WardrobeDatabase.open(context,owner)
            WardrobeRepository(db,owner).use { repo ->
                assertEquals("Original shirt",repo.getItem(garment).name)
                assertEquals(outfit,db.wardrobeDao().findPlan(owner,plan)!!.outfitId)
                assertNotNull(db.wardrobeDao().pendingRecord(owner,"plan",plan))
                val trip=repo.savePackingList(null,PackingDraft("New trip")); repo.addPackingItems(trip.id,setOf(garment))
                assertEquals(garment,repo.packingItems.first().single().clothingItemId)
            }
        } finally { context.deleteDatabase(name) }
    }
}
