package com.kralnugames.filebyfile.data

import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.kralnugames.filebyfile.core.*

/**
 * The only code in the app that can move or delete a real file.
 * Every way in, apart from putting things back, takes a [TrashPlan], and only [TrashGate.approve] can make one.
 */
class Mover(ctx: Context) {
    private val cr = ctx.contentResolver

    /** Android shows its own confirmation for this. Nothing moves unless the person says yes to that too. */
    fun trashRequest(plan: TrashPlan, batch: Int): IntentSender {
        check(plan.way == Way.ASKED)
        val uris = plan.batches[batch].map { f -> check(f.source == Source.MEDIA); Uri.parse(f.id) }
        return askAndroid { MediaStore.createTrashRequest(cr, uris, true).intentSender }
    }

    /** Android's own trash, for files it won't ask about. The plan can only exist after the app's own separate yes. Says nothing about success: look afterwards. */
    fun trashUnasked(plan: TrashPlan, f: FileItem) { check(plan.way == Way.UNASKED && f in plan.files && f.source == Source.FILE); setTrashed(f, true) }
    fun restoreUnasked(f: FileItem) { check(f.source == Source.FILE); setTrashed(f, false) }
    private fun setTrashed(f: FileItem, on: Boolean) {
        val how = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
        try { cr.update(Uri.parse(f.id), ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, if (on) 1 else 0) }, how) } catch (e: Exception) { }
    }

    /** Puts files back where they were. The opposite of dangerous, so it needs no plan; Android still asks. */
    fun restoreRequest(files: List<FileItem>): IntentSender = askAndroid { MediaStore.createTrashRequest(cr, files.map { Uri.parse(it.id) }, false).intentSender }

    /** Picked folders have no trash, so this is for good. The plan can only exist after its own separate yes. */
    fun deleteForGood(plan: TrashPlan, f: FileItem): Boolean {
        check(plan.way == Way.FOR_GOOD && f in plan.files && f.source == Source.DOC)
        return try { DocumentsContract.deleteDocument(cr, Uri.parse(f.id)) } catch (e: Exception) { false }
    }
}
