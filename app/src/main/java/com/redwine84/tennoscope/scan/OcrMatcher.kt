package com.redwine84.tennoscope.scan

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.redwine84.tennoscope.domain.ItemMatcher

class OcrMatcher {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    fun close() { recognizer.close() }\n    fun scan(bitmap: Bitmap, dictionary: Collection<String>, onResult: (List<Pair<String, Double>>) -> Unit) {
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                val lines = result.textBlocks.flatMap { it.lines }.mapNotNull { ItemMatcher.match(it.text, dictionary) }
                onResult(lines.distinctBy { it.first })
            }.addOnFailureListener { onResult(emptyList()) }
    }
}
