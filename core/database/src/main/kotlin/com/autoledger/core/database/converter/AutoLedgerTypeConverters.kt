package com.autoledger.core.database.converter

import androidx.room.TypeConverter
import com.autoledger.core.model.CaptureChannel
import com.autoledger.core.model.FieldProvenance
import com.autoledger.core.model.TransactionStatus
import com.autoledger.core.model.TransactionType
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.math.BigDecimal

/**
 * Room 类型转换器：
 * - BigDecimal（汇率）严格以十进制字符串存取，绝不经过 Double。
 * - FieldProvenance 使用 kotlinx.serialization 存取。
 */
class AutoLedgerTypeConverters {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    @TypeConverter
    fun fromBigDecimal(value: BigDecimal?): String? = value?.toPlainString()

    @TypeConverter
    fun toBigDecimal(value: String?): BigDecimal? = value?.let(::BigDecimal)

    @TypeConverter
    fun fromTransactionType(value: TransactionType): String = value.name

    @TypeConverter
    fun toTransactionType(value: String): TransactionType = TransactionType.valueOf(value)

    @TypeConverter
    fun fromTransactionStatus(value: TransactionStatus): String = value.name

    @TypeConverter
    fun toTransactionStatus(value: String): TransactionStatus = TransactionStatus.valueOf(value)

    @TypeConverter
    fun fromCaptureChannel(value: CaptureChannel): String = value.name

    @TypeConverter
    fun toCaptureChannel(value: String): CaptureChannel = CaptureChannel.valueOf(value)

    @TypeConverter
    fun fromFieldProvenance(value: FieldProvenance): String = json.encodeToString(value)

    @TypeConverter
    fun toFieldProvenance(value: String): FieldProvenance =
        runCatching { json.decodeFromString<FieldProvenance>(value) }
            .getOrDefault(FieldProvenance())
}
