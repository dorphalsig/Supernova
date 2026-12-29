package app.suprnova.core.sync

import app.suprnova.core.catalog.CHANNEL_RULES_VERSION
import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.catalog.ChannelRulesMaker
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.publicfiles.FileResult
import app.suprnova.core.publicfiles.PublicFiles
import app.suprnova.core.storage.DueStep
import app.suprnova.core.storage.SortBasis
import app.suprnova.core.storage.TitleStore
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("sync")

/** Where the channel reference of iptv-org lies. [PublicFiles.download] gets its seven tables as one unit. */
private const val REFERENCE_ADDRESS = "https://raw.githubusercontent.com/iptv-org/database/master/data/"

/**
 * Downloads the channel reference and sorts the channels of an account.
 *
 * Sorting is wanted only if [TitleStore.sortingDue] says so: the channels changed, or the version of the reference or of
 * the rules differs from the last sorting. So a load without the reference sorts by the other sources, and sorts again
 * when the reference arrives.
 *
 * The parts that don't exist when the graph creates this class come as functions.
 *
 * @param folder where the tables of the reference lie
 * @param store the thread for the sorting
 */
internal class SortSteps(
    private val publicFiles: () -> PublicFiles,
    private val rules: () -> ChannelRulesMaker,
    private val titles: () -> TitleStore,
    private val folder: File,
    private val store: CoroutineDispatcher,
    private val now: () -> Long,
    private val zone: () -> ZoneId,
    private val turns: StoreTurns = StoreTurns(),
) : StepRunner {

    override val steps: Set<SyncStep> = setOf(SyncStep.CHANNEL_REFERENCE, SyncStep.SORT_CHANNELS)

    /**
     * The version of the reference on the device, 0 without one, or null if it has to be read. Reading all tables only for
     * their version after every step would cost too much. Only a download changes it.
     */
    private var version: Long? = null

    override suspend fun wanted(account: AccountId): List<WantedStep> {
        // The reference belongs to no account.
        val reference = WantedStep(DueStep(null, SyncStep.CHANNEL_REFERENCE), Tunables.FILES_INTERVAL.inWholeHours.toInt())
        val current = version ?: (publicFiles().channelReference(folder)?.version ?: 0).also { version = it }
        if (!titles().sortingDue(account, SortBasis(CHANNEL_RULES_VERSION, current))) return listOf(reference)
        return listOf(reference, WantedStep(DueStep(account, SyncStep.SORT_CHANNELS), 0))
    }

    override suspend fun run(step: DueStep, progress: (StepProgress) -> Unit): StepResult =
        if (step.step == SyncStep.CHANNEL_REFERENCE) download() else turns.forChannels { sort(checkNotNull(step.account)) }

    private suspend fun download(): StepResult =
        when (val result = publicFiles().download(REFERENCE_ADDRESS, folder)) {
            FileResult.Saved -> {
                version = null
                StepResult.Done
            }
            is FileResult.Failed -> StepResult.Failed(result.problem)
        }

    /** Sorts all channels of the account in one go, because some rules count over the whole list. */
    private suspend fun sort(account: AccountId): StepResult {
        val reference = publicFiles().channelReference(folder) ?: ChannelReference.EMPTY
        log.info("Sorting the channels of account {} with reference version {}", account.value, reference.version)
        val raw = titles().rawChannels(account)
        val series = titles().seriesTitles(account)
        // The rules only compute, so a cancel is looked for between their parts.
        val (sorted, grouped) = withContext(store) {
            val channelRules = rules().make(reference)
            ensureActive()
            val clean = channelRules.clean(raw, Instant.ofEpochSecond(now()).atZone(zone()).toLocalDate(), zone())
            ensureActive()
            val sorted = channelRules.sort(clean, series)
            ensureActive()
            sorted to channelRules.titles(sorted)
        }
        val basis = SortBasis(CHANNEL_RULES_VERSION, reference.version)
        val written = titles().saveChannels(account, basis, sorted, grouped)
        log.info("Sorting of account {} ended, saved: {}", account.value, written is Written.Ok)
        return if (written is Written.Ok) StepResult.Done else StepResult.Failed(SyncProblem.STORAGE_FULL)
    }
}
