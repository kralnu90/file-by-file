package com.kralnugames.filebyfile.data

import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.kralnugames.filebyfile.core.*

/**
 * The only code in the app that can move or delete a real file.
 * Both ways in take a [TrashPlan], and only [TrashGate.approve] can make one.
 */
class Mover(ctx: Context) {
    private val cr = ctx.contentResolver

    /** Android shows its own confirmation for this. Nothing moves unless the person says yes to that too. */
    fun trashRequest(plan: TrashPlan, batch: Int): IntentSender {
        check(!plan.permanent)
        val uris = plan.batches[batch].map { f -> check(f.source == Source.MEDIA); Uri.parse(f.id) }
        return askAndroid { MediaStore.createTrashRequest(cr, uris, true).intentSender }
    }

    /** Puts files back where they were. The opposite of dangerous, so it needs no plan; Android still asks. */
    fun restoreRequest(files: List<FileItem>): IntentSender = askAndroid { MediaStore.createTrashRequest(cr, files.map { Uri.parse(it.id) }, false).intentSender }

    /** Picked folders have no trash, so this is for good. The plan can only exist after its own separate yes. */
    fun deleteForGood(plan: TrashPlan, f: FileItem): Boolean {
        check(plan.permanent && f in plan.files && f.source == Source.DOC)
        return try { DocumentsContract.deleteDocument(cr, Uri.parse(f.id)) } catch (e: Exception) { false }
    }
}
