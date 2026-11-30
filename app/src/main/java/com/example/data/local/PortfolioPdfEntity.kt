package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.PortfolioPdfDocument

@Entity(tableName = "portfolio_pdfs")
data class PortfolioPdfEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val localFilePath: String,
    val fileSizeBytes: Long,
    val pageCount: Int,
    val addedAtMillis: Long
) {
    fun toDomain(): PortfolioPdfDocument = PortfolioPdfDocument(
        id = id,
        fileName = fileName,
        localFilePath = localFilePath,
        fileSizeBytes = fileSizeBytes,
        pageCount = pageCount,
        addedAtMillis = addedAtMillis
    )

    companion object {
        fun fromDomain(doc: PortfolioPdfDocument): PortfolioPdfEntity = PortfolioPdfEntity(
            id = doc.id,
            fileName = doc.fileName,
            localFilePath = doc.localFilePath,
            fileSizeBytes = doc.fileSizeBytes,
            pageCount = doc.pageCount,
            addedAtMillis = doc.addedAtMillis
        )
    }
}
