package com.autoledger.feature.reconcile.imap

import com.autoledger.core.database.dao.TransactionSourceEventDao
import com.autoledger.core.rules.fusion.FusionOutcome
import com.autoledger.core.rules.fusion.TransactionFusionEngine
import jakarta.mail.Address
import jakarta.mail.FetchProfile
import jakarta.mail.Folder
import jakarta.mail.Message
import jakarta.mail.Multipart
import jakarta.mail.Part
import jakarta.mail.Session
import jakarta.mail.internet.InternetAddress
import jakarta.mail.search.AndTerm
import jakarta.mail.search.ComparisonTerm
import jakarta.mail.search.FromStringTerm
import jakarta.mail.search.OrTerm
import jakarta.mail.search.ReceivedDateTerm
import jakarta.mail.search.SearchTerm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.Properties
import javax.inject.Inject
import javax.inject.Singleton

data class ImapSyncSummary(
    val messagesFetched: Int,
    val eventsProcessed: Int,
    val createdCount: Int,
    val mergedCount: Int,
    val settledPreAuthCount: Int,
    val duplicateIgnoredCount: Int,
    val skippedCount: Int,
)

/**
 * 纯本地 IMAP 协议拉取器（基于 Jakarta Mail / Angus Mail）：
 * - 强制 IMAPS + TLS 证书主机名校验，仅使用用户配置的应用专用密码，不经由任何第三方中转服务器。
 * - 自动从回溯窗口拉取白名单发卡行交易提醒与电子对账单，按发送时间正序送入融合引擎核销预授权与校准汇率。
 */
@Singleton
class ImapEmailSyncClient @Inject constructor(
    private val configStore: ImapConfigStore,
    private val fusionEngine: TransactionFusionEngine,
    private val sourceEventDao: TransactionSourceEventDao,
) {

    suspend fun syncNow(forceFullLookback: Boolean = false): Result<ImapSyncSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val config = configStore.loadConfig()
            require(config.enabled) { "IMAP 对账未启用" }
            require(config.username.isNotBlank() && config.host.isNotBlank()) { "请先完善 IMAP 服务器与账号" }
            val password = configStore.loadAppSpecificPassword()
                ?: error("未配置邮箱应用专用密码")

            val props = Properties().apply {
                put("mail.store.protocol", "imaps")
                put("mail.imaps.host", config.host)
                put("mail.imaps.port", config.port.toString())
                put("mail.imaps.ssl.enable", config.useSsl.toString())
                put("mail.imaps.ssl.checkserveridentity", "true")
                put("mail.imaps.connectiontimeout", "12000")
                put("mail.imaps.timeout", "20000")
                put("mail.imaps.writetimeout", "15000")
                // 增大单次拉取缓冲区（默认仅 16KB），大幅减少大邮件分片往返次数
                put("mail.imaps.fetchsize", "1048576")
            }

            val session = Session.getInstance(props)
            val store = session.getStore("imaps")
            var fetched = 0
            var processed = 0
            var created = 0
            var merged = 0
            var settled = 0
            var duplicates = 0
            var skipped = 0

            val nowMs = System.currentTimeMillis()
            val sinceMs = if (!forceFullLookback && config.lastSyncedEpochMs > 0L) {
                // 回退 24 小时防止银行延迟发信漏拉，幂等由 sourceHash 兜底
                (config.lastSyncedEpochMs - 24L * 3600_000L).coerceAtLeast(0L)
            } else {
                nowMs - config.initialLookbackDays * 24L * 3600_000L
            }

            try {
                store.connect(config.host, config.port, config.username, password)
                val folder = store.getFolder(config.folderName)
                folder.open(Folder.READ_ONLY)
                try {
                    // 1. 服务端组合搜索（日期 + 发件人白名单），避免客户端逐封拉取无关邮件的信封导致 N+1 耗时
                    val dateTerm: SearchTerm = ReceivedDateTerm(ComparisonTerm.GE, Date(sinceMs))
                    val searchTerm: SearchTerm = buildServerSearchTerm(dateTerm, config.senderAllowlist)
                    val matchedArray: Array<Message> = runCatching { folder.search(searchTerm) }
                        .getOrElse { folder.search(dateTerm) }

                    // 仅保留最新 80 封候选邮件，防止历史海量邮件阻塞
                    val boundedMessages = if (matchedArray.size > MAX_MESSAGES_PER_SYNC) {
                        matchedArray.copyOfRange(matchedArray.size - MAX_MESSAGES_PER_SYNC, matchedArray.size)
                    } else {
                        matchedArray
                    }

                    // 2. 一次性批量预取所有候选邮件的 ENVELOPE 与 Message-ID（1 次网络往返替代 N 次）
                    if (boundedMessages.isNotEmpty()) {
                        val fp = FetchProfile().apply {
                            add(FetchProfile.Item.ENVELOPE)
                            add("Message-ID")
                        }
                        folder.fetch(boundedMessages, fp)
                    }

                    val messages = boundedMessages
                        .sortedBy { it.sentDate?.time ?: it.receivedDate?.time ?: nowMs }

                    for (msg in messages) {
                        val sender = extractSender(msg.from)
                        if (config.senderAllowlist.isNotEmpty() &&
                            config.senderAllowlist.none { sender.contains(it, ignoreCase = true) }
                        ) {
                            continue
                        }

                        fetched++
                        val subject = msg.subject.orEmpty()
                        val sentMs = msg.sentDate?.time ?: msg.receivedDate?.time ?: nowMs
                        val messageId = msg.getHeader("Message-ID")?.firstOrNull()
                            ?: "${sender}_${sentMs}_${subject.hashCode()}"

                        // 3. 若该单封邮件已处理过，直接跳过正文下载（重复同步毫秒级完成）
                        val quickHash = EmailContentExtractor.singleMessageSourceHash(messageId, sender, sentMs)
                        if (sourceEventDao.existsBySourceHash(quickHash)) {
                            duplicates++
                            continue
                        }

                        val bodyText = extractBodyText(msg)
                        if (bodyText.isBlank()) continue

                        val fallbackCard4 = Regex("(?:尾号|账户|Card\\s*\\*+)(\\d{4})", RegexOption.IGNORE_CASE)
                            .find(subject + " " + bodyText)
                            ?.groupValues
                            ?.get(1)

                        val events = EmailContentExtractor.toRawEvents(
                            messageId = messageId,
                            sender = sender,
                            subject = subject,
                            sentAtEpochMs = sentMs,
                            cleanedBody = bodyText,
                            fallbackCardLast4 = fallbackCard4,
                        )

                        for (event in events) {
                            processed++
                            when (fusionEngine.ingest(event)) {
                                is FusionOutcome.Created -> created++
                                is FusionOutcome.Merged -> merged++
                                is FusionOutcome.SettledPreAuth -> settled++
                                is FusionOutcome.DuplicateIgnored -> duplicates++
                                is FusionOutcome.Skipped -> skipped++
                            }
                        }
                    }
                } finally {
                    if (folder.isOpen) folder.close(false)
                }
            } finally {
                if (store.isConnected) store.close()
            }

            if (fetched > 0) {
                configStore.updateLastSyncedEpochMs(nowMs)
            }
            ImapSyncSummary(
                messagesFetched = fetched,
                eventsProcessed = processed,
                createdCount = created,
                mergedCount = merged,
                settledPreAuthCount = settled,
                duplicateIgnoredCount = duplicates,
                skippedCount = skipped,
            )
        }
    }

    private fun buildServerSearchTerm(dateTerm: SearchTerm, allowlist: List<String>): SearchTerm {
        val cleaned = allowlist.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return dateTerm
        val fromTerms = cleaned.map { FromStringTerm(it) }.toTypedArray()
        val senderTerm: SearchTerm = if (fromTerms.size == 1) fromTerms[0] else OrTerm(fromTerms)
        return AndTerm(dateTerm, senderTerm)
    }

    private fun extractSender(addresses: Array<Address>?): String {
        val first = addresses?.firstOrNull() ?: return ""
        return if (first is InternetAddress) {
            "${first.personal.orEmpty()} <${first.address.orEmpty()}>".trim()
        } else {
            first.toString()
        }
    }

    private fun extractBodyText(part: Part): String {
        return when {
            part.isMimeType("text/plain") -> part.content?.toString().orEmpty()
            part.isMimeType("text/html") -> EmailContentExtractor.htmlToCleanText(part.content?.toString().orEmpty())
            part.isMimeType("multipart/*") -> {
                val mp = part.content as? Multipart ?: return ""
                val plainParts = mutableListOf<String>()
                val htmlParts = mutableListOf<String>()
                for (i in 0 until mp.count) {
                    val bp = mp.getBodyPart(i)
                    when {
                        Part.ATTACHMENT.equals(bp.disposition, ignoreCase = true) -> Unit
                        bp.isMimeType("text/plain") -> plainParts += bp.content?.toString().orEmpty()
                        bp.isMimeType("text/html") -> htmlParts += EmailContentExtractor.htmlToCleanText(bp.content?.toString().orEmpty())
                        bp.isMimeType("multipart/*") -> plainParts += extractBodyText(bp)
                    }
                }
                // 电子对账单表格往往仅存在于 HTML 部分，若 HTML 内容更丰富则优先使用清洗后的 HTML
                val joinedHtml = htmlParts.joinToString("\n").trim()
                val joinedPlain = plainParts.joinToString("\n").trim()
                if (joinedHtml.length > joinedPlain.length) joinedHtml else joinedPlain
            }
            else -> ""
        }
    }

    private companion object {
        const val MAX_MESSAGES_PER_SYNC = 80
    }
}
