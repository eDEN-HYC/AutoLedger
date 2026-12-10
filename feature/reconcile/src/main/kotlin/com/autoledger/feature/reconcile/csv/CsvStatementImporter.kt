package com.autoledger.feature.reconcile.csv

import android.content.Context
import android.net.Uri
import android.util.Log
import com.autoledger.core.rules.fusion.FusionOutcome
import com.autoledger.core.rules.fusion.TransactionFusionEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

data class StatementImportReport(
    val dialect: StatementDialect,
    val totalParsedRows: Int,
    val createdCount: Int,
    val mergedCount: Int,
    val settledPreAuthCount: Int,
    val duplicateIgnoredCount: Int,
    val skippedCount: Int,
)

/**
 * 微信 / 支付宝 / 万事达 CSV 账单导入与核销协调器（支持 Android SAF Uri）。
 */
@Singleton
class CsvStatementImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fusionEngine: TransactionFusionEngine,
) {

    suspend fun importFromUri(uri: Uri): Result<StatementImportReport> = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openInputStream(uri)
                ?: error("无法打开所选账单文件")
            stream.use { importFromStream(it).getOrThrow() }
        }
    }

    suspend fun importFromStream(inputStream: InputStream): Result<StatementImportReport> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = inputStream.readBytes()
            val parsedOutput = StatementCsvParser.parse(bytes).getOrThrow()

            var created = 0
            var merged = 0
            var settled = 0
            var duplicates = 0
            var skipped = parsedOutput.skippedRowCount

            for (row in parsedOutput.rows) {
                val event = row.toRawTransactionEvent()
                when (fusionEngine.ingest(event)) {
                    is FusionOutcome.Created -> created++
                    is FusionOutcome.Merged -> merged++
                    is FusionOutcome.SettledPreAuth -> settled++
                    is FusionOutcome.DuplicateIgnored -> duplicates++
                    is FusionOutcome.Skipped -> skipped++
                }
            }

            val report = StatementImportReport(
                dialect = parsedOutput.dialect,
                totalParsedRows = parsedOutput.rows.size,
                createdCount = created,
                mergedCount = merged,
                settledPreAuthCount = settled,
                duplicateIgnoredCount = duplicates,
                skippedCount = skipped,
            )
            runCatching {
                Log.i(
                    "AutoLedgerA11y",
                    "CSV_IMPORT dialect=${report.dialect} parsed=${report.totalParsedRows} created=$created merged=$merged settled=$settled dup=$duplicates skipped=$skipped"
                )
            }
            report
        }
    }
}
