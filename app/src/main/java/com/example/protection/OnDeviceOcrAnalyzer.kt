package com.example.protection

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

interface OcrTextRecognizer {
    suspend fun recognizeText(bitmap: Bitmap): OcrReadResult
}

data class OcrReadResult(
    val extractedText: String,
    val succeeded: Boolean,
    val errorNote: String? = null
)

class MlKitOcrTextRecognizer : OcrTextRecognizer {
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun recognizeText(bitmap: Bitmap): OcrReadResult {
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { cont ->
                recognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        if (cont.isActive) {
                            cont.resume(
                                OcrReadResult(
                                    extractedText = visionText.text.trim(),
                                    succeeded = true
                                )
                            )
                        }
                    }
                    .addOnFailureListener { exc ->
                        if (cont.isActive) {
                            cont.resume(
                                OcrReadResult(
                                    extractedText = "",
                                    succeeded = false,
                                    errorNote = exc.localizedMessage ?: "ML Kit OCR failed"
                                )
                            )
                        }
                    }
            }
        } catch (t: Throwable) {
            // Safe degradation when Play Services / ML Kit Context isn't initialized (e.g., JVM unit runtime)
            OcrReadResult(
                extractedText = "",
                succeeded = false,
                errorNote = t.localizedMessage ?: "OCR unavailable"
            )
        }
    }
}
