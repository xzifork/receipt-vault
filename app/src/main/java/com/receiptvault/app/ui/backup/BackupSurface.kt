package com.receiptvault.app.ui.backup

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.receiptvault.app.R
import com.receiptvault.app.data.archive.RestoreRefusal
import com.receiptvault.app.data.archive.RestoreSummary
import com.receiptvault.app.ui.components.AppButton
import com.receiptvault.app.ui.components.AppButtonStyle
import com.receiptvault.app.ui.components.BlockingDialog
import com.receiptvault.app.ui.components.JobLine
import com.receiptvault.app.ui.components.JobStage
import com.receiptvault.app.ui.components.JobSurface
import com.receiptvault.app.ui.components.JobSurfaceTestTags
import com.receiptvault.app.ui.components.JobTone
import com.receiptvault.app.ui.components.NoticeCard
import com.receiptvault.app.ui.components.ProblemCodeChip
import com.receiptvault.app.ui.components.SegmentedProgressBar
import com.receiptvault.app.ui.components.StageList
import com.receiptvault.app.ui.components.StageState
import com.receiptvault.app.ui.components.StatRow
import com.receiptvault.app.ui.components.StatRows
import com.receiptvault.app.ui.components.SurfaceButtons
import com.receiptvault.app.ui.components.statRows
import com.receiptvault.app.ui.components.tapGuard
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

object BackupTestTags {
    /** The job surface (it replaced step ④'s backup dialogs). */
    const val SURFACE = "backup_surface"

    /** The segmented progress bar. */
    const val PROGRESS = JobSurfaceTestTags.PROGRESS

    /** The current stage: its label and its amount ("Saving the backup file", "120 MB of 1.2 GB"). */
    const val PHASE = JobSurfaceTestTags.CURRENT_STAGE
    const val CANCEL = "backup_cancel"
    const val RESTORE = "backup_restore"

    /** Done or OK on a result. */
    const val OK = "backup_ok"
    const val PROBLEM_CODE = "backup_problem_code"
    const val SAVE_PICKER_UNAVAILABLE = "backup_save_picker_unavailable"
    const val OPEN_PICKER_UNAVAILABLE = "backup_open_picker_unavailable"
}

/**
 * [BackupViewModel]'s job surface while a job, its question or its result is showing, and F3's dialogs when the save or
 * open screen cannot be shown. Drawn by AppContent above the back stack while the database is READY, so it covers every
 * screen; its BackHandler is composed after NavDisplay's, so Back never reaches the screen beneath.
 */
@Composable
fun BackupRoute(viewModel: BackupViewModel) {
    val state by viewModel.dialog.collectAsStateWithLifecycle()
    val problem by viewModel.blockingProblem.collectAsStateWithLifecycle()
    state?.let {
        BackupSurface(
            state = it,
            onCancel = viewModel::onCancel,
            onRestore = viewModel::onConfirmRestore,
            onDismissQuestion = viewModel::onDismissQuestion,
            onDone = viewModel::onOk,
        )
    }
    problem?.let { BackupBlockingDialog(it, onOk = viewModel::onBlockingProblemAcknowledged) }
}

/** F3: "No app can save files" / "No app can open files" with OK. */
@Composable
fun BackupBlockingDialog(problem: BackupBlockingProblem, onOk: () -> Unit) {
    when (problem) {
        BackupBlockingProblem.SAVE_PICKER_UNAVAILABLE -> BlockingDialog(
            title = stringResource(R.string.export_picker_unavailable_title),
            message = stringResource(R.string.export_picker_unavailable_message),
            onOk = onOk,
            modifier = Modifier.testTag(BackupTestTags.SAVE_PICKER_UNAVAILABLE),
        )
        BackupBlockingProblem.OPEN_PICKER_UNAVAILABLE -> BlockingDialog(
            title = stringResource(R.string.restore_picker_unavailable_title),
            message = stringResource(R.string.restore_picker_unavailable_message),
            onOk = onOk,
            modifier = Modifier.testTag(BackupTestTags.OPEN_PICKER_UNAVAILABLE),
        )
    }
}

/**
 * The full-screen job surface of backup and restore (docs/plans/step-4b-ui-polish.md, sections 1.13, 2.1 and 2.5),
 * stateless. One screen that changes in place, cross-fading 150 ms between its kinds: reading → question → progress →
 * result. From the frame the kind changes, the surface ignores taps for longer than the fade ([tapGuard]), so neither
 * the outgoing kind's buttons nor the barely visible incoming ones can be pressed by a tap aimed at what was there (the
 * second tap on Restore never presses the progress's Cancel, a Cancel just as a job finishes never presses Restore or
 * Done).
 * - It fills the window on the screen background and its bottom layer consumes every pointer event its content does
 *   not take, so nothing beneath can be touched; it is a traversal group for TalkBack (the caller hides the content
 *   beneath from accessibility).
 * - Reading and running ([BackupDialogState.Progress]): numbered stages with the segmented bar, the current amount,
 *   "Keep the app open. Leaving may stop it." and a full-width Cancel ("Cancelling…", disabled, after a tap). Only
 *   then is the screen kept on.
 * - The restore question: Cancel and Restore; Back = Cancel.
 * - Results: rows of labels and numbers (only the non-zero ones), at most two short lines, a problem code, and Done or OK.
 * - Back does nothing except on the question, so it never reaches the screen beneath and never leaves the app.
 */
@Composable
fun BackupSurface(
    state: BackupDialogState,
    onCancel: () -> Unit,
    onRestore: () -> Unit,
    onDismissQuestion: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state is BackupDialogState.Progress) KeepScreenOn()
    val currentState by rememberUpdatedState(state)
    val currentOnDismissQuestion by rememberUpdatedState(onDismissQuestion)
    BackHandler {
        if (currentState is BackupDialogState.RestoreQuestion) currentOnDismissQuestion()
    }
    Box(
        modifier
            .fillMaxSize()
            .background(ReceiptVaultTheme.colors.bg)
            .semantics { isTraversalGroup = true }
            .testTag(BackupTestTags.SURFACE),
    ) {
        // The bottom layer takes every touch the content above does not, so the surface is always hit and nothing
        // beneath it is (hit testing stops at the first sibling hit). It is a sibling of the content, not its parent,
        // because a parent consuming events would cancel its buttons' own taps.
        Spacer(
            Modifier
                .fillMaxSize()
                .consumeAllPointerInput(),
        )
        // The guard sits outside the cross-fade, so it covers both contents and is restarted in the same composition
        // that changes the kind, before the incoming content can take a tap. Progress updates of the same kind change
        // in place and leave it alone.
        AnimatedContent(
            targetState = state,
            modifier = Modifier
                .fillMaxSize()
                .tapGuard(key = state::class),
            contentKey = { it::class },
            transitionSpec = { fadeIn(tween(CROSS_FADE_MILLIS)) togetherWith fadeOut(tween(CROSS_FADE_MILLIS)) },
            label = "backup surface",
        ) { target ->
            when (target) {
                is BackupDialogState.Progress -> ProgressContent(target, onCancel)
                is BackupDialogState.RestoreQuestion -> QuestionContent(target, onRestore, onDismissQuestion)
                is BackupDialogState.ExportSaved -> ExportSavedContent(target, onDone)
                is BackupDialogState.ExportNotSaved -> ExportNotSavedContent(target, onDone)
                is BackupDialogState.RestoreDone -> RestoreDoneContent(target.summary, onDone)
                is BackupDialogState.RestoreError -> RestoreErrorContent(target, onDone)
            }
        }
    }
}

/** Shorter than [com.receiptvault.app.ui.components.TAP_GUARD_MILLIS], so the guard outlasts the fade. */
private const val CROSS_FADE_MILLIS = 150

/** Consumes every change of every pointer event that reaches it (presses, moves, scrolls, not only clicks). */
private fun Modifier.consumeAllPointerInput(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent().changes.forEach { it.consume() }
        }
    }
}

/** Keeps the screen on while composed: `View.keepScreenOn`, the Compose form of FLAG_KEEP_SCREEN_ON. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/**
 * The stages of a job and where [phase] stands among them: an export has three (reading, saving, checking), the
 * restore's pre-check one (reading the backup), a restore two (checking, adding).
 */
internal fun backupStageStates(restore: Boolean, phase: BackupPhase): List<Pair<BackupPhase, StageState>> {
    val phases = when {
        !restore -> listOf(BackupPhase.READING_RECEIPTS, BackupPhase.WRITING, BackupPhase.VERIFYING)
        phase == BackupPhase.READING_BACKUP -> listOf(BackupPhase.READING_BACKUP)
        else -> listOf(BackupPhase.CHECKING, BackupPhase.ADDING)
    }
    val current = phases.indexOf(phase)
    return phases.mapIndexed { index, stage ->
        stage to when {
            index < current -> StageState.Done
            index == current -> StageState.Current
            else -> StageState.Upcoming
        }
    }
}

@Composable
private fun ProgressContent(state: BackupDialogState.Progress, onCancel: () -> Unit) {
    val amount = when {
        state.phase == BackupPhase.ADDING ->
            pluralStringResource(R.plurals.backup_progress_receipts, state.total, state.done, state.total)
        state.sizeDone != null && state.sizeTotal != null ->
            stringResource(R.string.backup_progress_size, state.sizeDone, state.sizeTotal)
        else -> null
    }
    val stages = backupStageStates(state.restore, state.phase).map { (phase, stageState) ->
        val current = stageState == StageState.Current
        JobStage(
            label = stringResource(phase.text),
            state = stageState,
            detail = if (current) amount else null,
            progress = if (current) state.fraction else null,
        )
    }
    JobSurface(
        title = stringResource(if (state.restore) R.string.restore_title else R.string.export_title),
        icon = if (state.restore) R.drawable.ic_down else R.drawable.ic_up,
        footer = { NoticeCard(R.drawable.ic_phone, stringResource(R.string.backup_keep_open)) },
        bottomBar = {
            AppButton(
                text = stringResource(if (state.cancelling) R.string.backup_cancelling else R.string.backup_cancel),
                onClick = onCancel,
                style = AppButtonStyle.Tonal,
                enabled = !state.cancelling,
                modifier = Modifier
                    .weight(1f)
                    .testTag(BackupTestTags.CANCEL),
            )
        },
    ) {
        SegmentedProgressBar(stages)
        StageList(stages)
    }
}

@Composable
private fun QuestionContent(state: BackupDialogState.RestoreQuestion, onRestore: () -> Unit, onDismiss: () -> Unit) {
    val texts = rememberStatTexts()
    JobSurface(
        title = stringResource(R.string.restore_confirm_title),
        icon = R.drawable.ic_down,
        bottomBar = {
            SurfaceButtons(
                dismiss = {
                    AppButton(
                        text = stringResource(R.string.backup_cancel),
                        onClick = onDismiss,
                        style = AppButtonStyle.Tonal,
                        modifier = Modifier.testTag(BackupTestTags.CANCEL),
                    )
                },
                confirm = {
                    AppButton(
                        text = stringResource(R.string.restore_confirm_action),
                        onClick = onRestore,
                        modifier = Modifier.testTag(BackupTestTags.RESTORE),
                    )
                },
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        ResultRows(statRows(restoreQuestionLines(state, texts)))
        // At most two lines: the merge rule when receipts are already here, and what "To add" can include.
        if (state.present > 0) JobLine(R.drawable.ic_info, stringResource(R.string.restore_confirm_unchanged))
        if (state.toAdd > 0) JobLine(R.drawable.ic_info, stringResource(R.string.restore_confirm_deleted_since))
    }
}

@Composable
private fun ExportSavedContent(state: BackupDialogState.ExportSaved, onDone: () -> Unit) {
    val texts = rememberStatTexts()
    ResultSurface(
        title = stringResource(R.string.export_done_title),
        icon = R.drawable.ic_check_circle,
        button = stringResource(R.string.backup_done),
        onButton = onDone,
    ) {
        ResultRows(statRows(exportSavedLines(state, texts)))
        JobLine(R.drawable.ic_lock, stringResource(R.string.export_not_encrypted))
    }
}

/** "Backup not saved": what to do, where the file stands, the problem code. "Backup cancelled": only the file's fate. */
@Composable
private fun ExportNotSavedContent(state: BackupDialogState.ExportNotSaved, onOk: () -> Unit) {
    ResultSurface(
        title = stringResource(if (state.cancelled) R.string.export_cancelled_title else R.string.export_failed_title),
        icon = if (state.cancelled) R.drawable.ic_stop else R.drawable.ic_alert,
        tone = if (state.cancelled) JobTone.Normal else JobTone.Problem,
        button = stringResource(R.string.backup_ok),
        onButton = onOk,
    ) {
        if (!state.cancelled) JobLine(R.drawable.ic_restore, stringResource(R.string.export_failed_message))
        JobLine(
            R.drawable.ic_file,
            when {
                state.fileUntouched -> stringResource(R.string.export_failed_file_untouched)
                state.fileDeleted -> stringResource(R.string.export_failed_deleted)
                state.fileName != null -> stringResource(R.string.export_failed_file_left, state.fileName)
                else -> stringResource(R.string.export_failed_file_left_unnamed)
            },
        )
        if (!state.cancelled) state.code?.let { ProblemCode(it) }
    }
}

@Composable
private fun RestoreDoneContent(summary: RestoreSummary, onDone: () -> Unit) {
    val texts = rememberStatTexts()
    ResultSurface(
        title = stringResource(
            when (summary.outcome) {
                RestoreSummary.Outcome.FINISHED -> R.string.restore_done_title
                RestoreSummary.Outcome.STOPPED -> R.string.restore_stopped_title
                RestoreSummary.Outcome.CANCELLED -> R.string.restore_cancelled_title
            },
        ),
        icon = if (summary.outcome == RestoreSummary.Outcome.FINISHED) R.drawable.ic_check_circle else R.drawable.ic_stop,
        button = stringResource(R.string.backup_done),
        onButton = onDone,
    ) {
        val rows = statRows(restoreDoneLines(summary, texts))
        if (rows.isNotEmpty()) ResultRows(rows)
        when {
            summary.outcome == RestoreSummary.Outcome.STOPPED -> JobLine(
                R.drawable.ic_restore,
                stringResource(
                    if (summary.planned > 0) R.string.restore_stopped_message else R.string.restore_stopped_message_repairs,
                ),
            )
            summary.outcome == RestoreSummary.Outcome.FINISHED && summary.failed > 0 ->
                JobLine(R.drawable.ic_restore, stringResource(R.string.restore_done_retry))
        }
    }
}

@Composable
private fun RestoreErrorContent(state: BackupDialogState.RestoreError, onOk: () -> Unit) {
    ResultSurface(
        title = stringResource(
            if (state.reason == RestoreRefusal.NO_SPACE) R.string.restore_error_no_space_title else R.string.restore_error_title,
        ),
        icon = R.drawable.ic_alert,
        tone = JobTone.Problem,
        button = stringResource(R.string.backup_ok),
        onButton = onOk,
    ) {
        val (icon, text) = when (state.reason) {
            RestoreRefusal.NOT_BACKUP -> R.drawable.ic_file to stringResource(R.string.restore_error_not_backup)
            RestoreRefusal.NEWER -> R.drawable.ic_update to stringResource(R.string.restore_error_newer)
            RestoreRefusal.DAMAGED -> R.drawable.ic_broken_image to stringResource(R.string.restore_error_damaged)
            RestoreRefusal.UNREADABLE -> R.drawable.ic_file to stringResource(R.string.restore_error_unreadable)
            RestoreRefusal.NO_SPACE ->
                R.drawable.ic_storage to stringResource(R.string.restore_error_no_space, state.amountToFree.orEmpty())
            RestoreRefusal.OTHER -> R.drawable.ic_info to stringResource(R.string.restore_error_other)
        }
        JobLine(icon, text)
        ProblemCode(state.reason.code)
    }
}

/** A result: its content, then one full-width button (Done or OK). */
@Composable
private fun ResultSurface(
    title: String,
    @DrawableRes icon: Int,
    button: String,
    onButton: () -> Unit,
    tone: JobTone = JobTone.Normal,
    content: @Composable ColumnScope.() -> Unit,
) {
    JobSurface(
        title = title,
        icon = icon,
        tone = tone,
        bottomBar = { FullWidthButton(button, onButton) },
        content = content,
    )
}

@Composable
private fun RowScope.FullWidthButton(text: String, onClick: () -> Unit) {
    AppButton(
        text = text,
        onClick = onClick,
        modifier = Modifier
            .weight(1f)
            .testTag(BackupTestTags.OK),
    )
}

/** The rows card with the space under it before the lines. */
@Composable
private fun ResultRows(rows: List<StatRow>) {
    StatRows(rows, Modifier.fillMaxWidth())
    Spacer(Modifier.height(12.dp))
}

/** "Problem code export-write", the code in ink 500. */
@Composable
private fun ProblemCode(code: String) {
    ProblemCodeChip(
        text = stringResource(R.string.backup_problem_code, code),
        code = code,
        modifier = Modifier.testTag(BackupTestTags.PROBLEM_CODE),
    )
}

/** The labels from strings.xml for the pure stat mappings. */
@Composable
private fun rememberStatTexts(): StatTexts {
    val resources = LocalResources.current
    return remember(resources) {
        object : StatTexts {
            override fun label(label: StatLabel): String = resources.getString(label.text)

            override fun addedOf(added: Int, planned: Int): String = resources.getString(R.string.stat_added_of, added, planned)
        }
    }
}
