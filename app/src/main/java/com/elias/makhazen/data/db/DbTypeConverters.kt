package com.elias.makhazen.data.db

import androidx.room.TypeConverter
import com.elias.makhazen.domain.model.DocumentType
import com.elias.makhazen.domain.model.MovementType
import com.elias.makhazen.domain.model.PaymentType
import com.elias.makhazen.domain.model.ScanJobStatus
import com.elias.makhazen.domain.model.StocktakeMode
import com.elias.makhazen.domain.model.StocktakeScope

class DbTypeConverters {
    @TypeConverter fun fromDocumentType(v: DocumentType): String = v.name
    @TypeConverter fun toDocumentType(v: String): DocumentType = DocumentType.valueOf(v)

    @TypeConverter fun fromPaymentType(v: PaymentType): String = v.name
    @TypeConverter fun toPaymentType(v: String): PaymentType = PaymentType.valueOf(v)

    @TypeConverter fun fromMovementType(v: MovementType): String = v.name
    @TypeConverter fun toMovementType(v: String): MovementType = MovementType.valueOf(v)

    @TypeConverter fun fromScanJobStatus(v: ScanJobStatus): String = v.name
    @TypeConverter fun toScanJobStatus(v: String): ScanJobStatus = ScanJobStatus.valueOf(v)

    @TypeConverter fun fromStocktakeMode(v: StocktakeMode): String = v.name
    @TypeConverter fun toStocktakeMode(v: String): StocktakeMode = StocktakeMode.valueOf(v)

    @TypeConverter fun fromStocktakeScope(v: StocktakeScope): String = v.name
    @TypeConverter fun toStocktakeScope(v: String): StocktakeScope = StocktakeScope.valueOf(v)
}
