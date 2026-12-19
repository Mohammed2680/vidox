package com.example.protection

class TextModerationAnalyzer {

    data class TextAnalysisResult(
        val classification: ContentSafetyClassification,
        val matchedTerms: List<String> = emptyList(),
        val confidence: Float = 0f,
        val reason: String = "No explicit sexual content detected"
    )

    /**
     * Evaluates spoken audio transcripts, song lyrics, and embedded audio captions.
     * Romantic expressions (حبيبي, حبيبتي, أحبك, عشق, اشتقت لك, Love, My love, Baby),
     * love songs, music, and ordinary relationship conversations are always classified SAFE.
     * Only unambiguous pornographic speech or explicit sexual sound descriptions trigger EXPLICIT_BLOCKED.
     */
    fun analyzeAudioTranscript(vararg transcripts: String?): TextAnalysisResult {
        val nonBlank = transcripts.filterNotNull().map { it.trim() }.filter { it.isNotEmpty() }
        if (nonBlank.isEmpty()) {
            return TextAnalysisResult(
                classification = ContentSafetyClassification.SAFE,
                reason = "No spoken explicit audio detected"
            )
        }
        val combined = nonBlank.joinToString("\n")
        val normalizedForms = buildNormalizedForms(combined)
        val matchedExplicitAudio = LinkedHashSet<String>()
        val matchedSuspicious = LinkedHashSet<String>()
        val allTokens = normalizedForms.flatMap { it.split(Regex("\\s+")) }.filter { it.isNotBlank() }.toSet()
        val hasSafeContext = allTokens.any { it in SAFE_CONTEXT_TERMS }

        for (form in normalizedForms) {
            val tokens = form.split(Regex("\\s+")).filter { it.isNotBlank() }

            // 1. Explicit sexual sounds / vocalizations / pornographic audio markers
            for (cue in EXPLICIT_AUDIO_CUES) {
                if (containsWholePhrase(form, tokens, cue)) {
                    matchedExplicitAudio.add(cue)
                }
            }

            // 2. Unambiguous explicit pornographic speech/phrases
            for (term in EXPLICIT_PHRASES) {
                if (containsWholePhrase(form, tokens, term)) {
                    matchedExplicitAudio.add(term)
                }
            }

            // 3. Spaced-out / obfuscated explicit words in transcripts/captions
            val collapsedShortRuns = collapseSingleCharRuns(tokens)
            val collapsedTokens = collapsedShortRuns.split(Regex("\\s+")).filter { it.isNotBlank() }
            for (term in EXPLICIT_PHRASES) {
                if (containsWholePhrase(collapsedShortRuns, collapsedTokens, term)) {
                    matchedExplicitAudio.add(term)
                }
            }

            // 4. Isolated ambiguous words (NEVER block on their own; mark SUSPICIOUS for visual corroboration)
            if (!hasSafeContext) {
                for (term in CONTEXT_SENSITIVE_TERMS) {
                    if (containsWholePhrase(form, tokens, term)) {
                        matchedSuspicious.add(term)
                    }
                }
            }
        }

        return when {
            matchedExplicitAudio.isNotEmpty() -> TextAnalysisResult(
                classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                matchedTerms = matchedExplicitAudio.toList(),
                confidence = (0.82f + matchedExplicitAudio.size * 0.05f).coerceAtMost(0.99f),
                reason = "Explicit sexual audio/speech confirmed: ${matchedExplicitAudio.joinToString(", ")}"
            )
            matchedSuspicious.isNotEmpty() -> TextAnalysisResult(
                classification = ContentSafetyClassification.SUSPICIOUS,
                matchedTerms = matchedSuspicious.toList(),
                confidence = 0.45f,
                reason = "Isolated context-sensitive term in audio requires visual verification"
            )
            hasSafeContext -> TextAnalysisResult(
                classification = ContentSafetyClassification.SAFE,
                reason = "Allowed romantic, musical, or ordinary conversational audio"
            )
            else -> TextAnalysisResult(
                classification = ContentSafetyClassification.SAFE,
                reason = "No explicit sexual audio or sounds detected"
            )
        }
    }

    fun analyzeTexts(vararg fields: String?): TextAnalysisResult {
        val nonBlank = fields.filterNotNull().map { it.trim() }.filter { it.isNotEmpty() }
        if (nonBlank.isEmpty()) {
            return TextAnalysisResult(ContentSafetyClassification.SAFE)
        }

        val combined = nonBlank.joinToString("\n")
        val normalizedForms = buildNormalizedForms(combined)
        val matchedExplicit = LinkedHashSet<String>()
        val matchedSuspicious = LinkedHashSet<String>()
        val allTokens = normalizedForms.flatMap { it.split(Regex("\\s+")) }.filter { it.isNotBlank() }.toSet()
        val hasEducationalOrRomanticContext = allTokens.any { it in SAFE_CONTEXT_TERMS }

        for (form in normalizedForms) {
            val tokens = form.split(Regex("\\s+")).filter { it.isNotBlank() }

            // 1. Direct unambiguous explicit phrase/word matching (ALWAYS blocked regardless of context)
            for (term in EXPLICIT_PHRASES) {
                if (containsWholePhrase(form, tokens, term)) {
                    matchedExplicit.add(term)
                }
            }

            // 2. Context-sensitive terms: only escalate when NOT in harmless romantic/educational/civic context
            for (term in CONTEXT_SENSITIVE_TERMS) {
                if (containsWholePhrase(form, tokens, term) && !hasEducationalOrRomanticContext) {
                    matchedSuspicious.add(term)
                }
            }

            // 3. Suspicious markers (only when not clearly romantic/educational)
            for (term in SUSPICIOUS_PHRASES) {
                if (containsWholePhrase(form, tokens, term) && !hasEducationalOrRomanticContext) {
                    matchedSuspicious.add(term)
                }
            }

            // 4. Spaced-out / obfuscated single-character sequences like "p o r n" or "س ك س"
            val collapsedShortRuns = collapseSingleCharRuns(tokens)
            val collapsedTokens = collapsedShortRuns.split(Regex("\\s+")).filter { it.isNotBlank() }
            for (term in EXPLICIT_PHRASES) {
                if (containsWholePhrase(collapsedShortRuns, collapsedTokens, term)) {
                    matchedExplicit.add(term)
                }
            }
        }

        return when {
            matchedExplicit.isNotEmpty() -> TextAnalysisResult(
                classification = ContentSafetyClassification.EXPLICIT_BLOCKED,
                matchedTerms = matchedExplicit.toList(),
                confidence = (0.78f + matchedExplicit.size * 0.06f).coerceAtMost(0.99f),
                reason = "Unambiguous explicit pornographic terms detected: ${matchedExplicit.joinToString(", ")}"
            )
            matchedSuspicious.isNotEmpty() -> TextAnalysisResult(
                classification = ContentSafetyClassification.SUSPICIOUS,
                matchedTerms = matchedSuspicious.toList(),
                confidence = 0.50f,
                reason = "Ambiguous or context-sensitive terms require full visual/audio inspection"
            )
            else -> TextAnalysisResult(
                classification = ContentSafetyClassification.SAFE,
                reason = if (hasEducationalOrRomanticContext) {
                    "Allowed romantic, musical, educational, or ordinary content"
                } else {
                    "No explicit sexual content detected"
                }
            )
        }
    }

    internal fun normalizeForModeration(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            // Skip Arabic diacritics, tatweel, and zero-width invisible obfuscation characters
            if (ch in '\u064B'..'\u065F' || ch == '\u0670' || ch == '\u0640' ||
                ch == '\u200B' || ch == '\u200C' || ch == '\u200D' || ch == '\u200E' || ch == '\u200F' || ch == '\uFEFF'
            ) {
                continue
            }
            val mapped = when (ch) {
                'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                'ى' -> 'ي'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                'ئ' -> 'ي'
                'گ' -> 'ك'
                'پ' -> 'ب'
                'چ' -> 'ج'
                'ڤ' -> 'ف'
                'А', 'а', 'Α', 'α' -> 'a'
                'В', 'в', 'Β' -> 'b'
                'Е', 'е', 'Ε', 'ε' -> 'e'
                'К', 'к', 'Κ' -> 'k'
                'М', 'м', 'Μ' -> 'm'
                'Н', 'н', 'Η' -> 'h'
                'О', 'о', 'Ο', 'ο' -> 'o'
                'Р', 'р', 'Ρ' -> 'p'
                'С', 'с' -> 'c'
                'Т', 'т', 'Τ' -> 't'
                'Х', 'х', 'Χ' -> 'x'
                'У', 'у' -> 'y'
                else -> ch.lowercaseChar()
            }
            sb.append(mapped)
        }

        // Convert common leetspeak / symbol substitutions ONLY inside non-purely-numeric tokens
        val rawTokens = sb.toString().split(Regex("\\s+"))
        return rawTokens.joinToString(" ") { tok ->
            if (tok.isBlank()) {
                ""
            } else if (tok.all { it.isDigit() }) {
                tok
            } else {
                val decoded = StringBuilder(tok.length)
                for (c in tok) {
                    val rep = when (c) {
                        '0' -> 'o'
                        '1', '!' -> 'i'
                        '3' -> 'e'
                        '4', '@' -> 'a'
                        '5', '$' -> 's'
                        '7', '+' -> 't'
                        '8' -> 'b'
                        '9' -> 'g'
                        '*', '_', '.', '-', '~', '^', '|' -> ' '
                        else -> c
                    }
                    decoded.append(rep)
                }
                decoded.toString().trim()
            }
        }.replace(Regex("\\s+"), " ").trim()
    }

    private fun buildNormalizedForms(input: String): List<String> {
        val primary = normalizeForModeration(input)
        // Form with inline separators stripped inside tokens (e.g. "p*rn" or "p.o.r.n" when spaces become collapsed)
        val collapsedPunct = primary.replace(Regex("(?<=\\b\\p{L})\\s+(?=\\p{L}\\b)"), "")
        // Form with elongated repeats collapsed (e.g. "seeeex" -> "sex", "سسسكس" -> "سكس")
        val collapsedRepeats = collapseRepeatedChars(primary)
        val collapsedBoth = collapseRepeatedChars(collapsedPunct)
        return listOf(primary, collapsedPunct, collapsedRepeats, collapsedBoth).distinct()
    }

    private fun collapseRepeatedChars(text: String): String {
        if (text.length <= 2) return text
        val out = StringBuilder(text.length)
        var prev = '\u0000'
        var count = 0
        for (ch in text) {
            if (ch == prev && ch.isLetter()) {
                count++
                if (count < 2) out.append(ch)
            } else {
                prev = ch
                count = 1
                out.append(ch)
            }
        }
        return out.toString()
    }

    private fun collapseSingleCharRuns(tokens: List<String>): String {
        if (tokens.isEmpty()) return ""
        val result = mutableListOf<String>()
        val run = StringBuilder()
        for (t in tokens) {
            if (t.length == 1 && t[0].isLetter()) {
                run.append(t)
            } else {
                if (run.isNotEmpty()) {
                    result.add(run.toString())
                    run.setLength(0)
                }
                result.add(t)
            }
        }
        if (run.isNotEmpty()) result.add(run.toString())
        return result.joinToString(" ")
    }

    private fun containsWholePhrase(normalizedText: String, tokens: List<String>, phrase: String): Boolean {
        val cleanPhrase = normalizeForModeration(phrase)
        if (cleanPhrase.isBlank()) return false

        // Multi-word phrase check
        if (cleanPhrase.contains(' ')) {
            val pattern = Regex("(?<!\\p{L})${Regex.escape(cleanPhrase)}(?!\\p{L})")
            return pattern.containsMatchIn(normalizedText)
        }

        // Single-token check: exact word match OR known safe prefix/compound when length >= 4
        return tokens.any { token ->
            if (token in SAFE_WHITELIST) return@any false
            if (token == cleanPhrase) return@any true
            if (cleanPhrase.length >= 4 && !SHORT_EXACT_ONLY_TERMS.contains(cleanPhrase)) {
                token.startsWith(cleanPhrase) && token.length <= cleanPhrase.length + 4
            } else {
                false
            }
        }
    }

    companion object {
        private val SHORT_EXACT_ONLY_TERMS = setOf(
            "sex", "xxx", "nude", "boob", "ass", "cock", "dick", "clit", "tits",
            "سكس", "نيك", "عري", "محن", "بورن", "طيز", "زب", "كس"
        )

        private val SAFE_WHITELIST = setOf(
            "essex", "sussex", "middlesex", "wessex", "classic", "class", "classes",
            "pass", "passage", "passenger", "passport", "compass", "asset", "assets",
            "assist", "assistant", "assassin", "analysis", "documentary", "cocktail",
            "titration", "title", "titles", "peacock", "hancock", "cockpit", "dickens",
            "تحليل", "مكتبه", "تعليم", "تعليمي", "وثائقي", "عائلي", "طبيعه",
            // Arabic words frequently misclassified as explicit
            "مثلي", "مثلك", "مثله", "مثلها", "مثلهم", "جنسيه", "الجنسيه", "جنسيات",
            "بجنسيه", "وجنسيه", "امثلي", "بمثلي"
        )

        private val SAFE_CONTEXT_TERMS = setOf(
            // Romantic, love, marriage, family, music, ordinary conversations (non-explicit)
            "love", "romance", "romantic", "wedding", "engagement", "bride", "groom",
            "marriage", "married", "couple", "couples", "affection", "kiss", "kissing",
            "hug", "hugs", "song", "songs", "music", "lyrics", "valentine", "anniversary",
            "heart", "sweet", "sweetheart", "emotional", "emotion", "story", "baby", "babe",
            "darling", "honey", "miss", "dear", "beloved", "relationship", "relationships",
            "feelings", "heartbreak", "forever", "together", "smile", "beautiful", "cute",
            "حب", "احبك", "بحبك", "حبيبي", "حبيبتي", "رومانسي", "رومانسيه", "زواج",
            "زفاف", "خطوبه", "عروس", "عريس", "قبله", "عناق", "اغنيه", "اغاني",
            "موسيقي", "شوق", "شوقي", "اشتقت", "وحشتني", "غرام", "عشق", "موده", "رحمه",
            "عائله", "قصه", "كلمات", "قلبي", "عمري", "روحي", "غالي", "غاليتي",
            "عزيزي", "عزيزتي", "حياتي", "معشوقي", "احساس", "مشاعر", "علاقه",
            "صداقه", "سعاده", "فرح", "شعر", "قصيده", "كليب", "تابعونا",
            // Educational, medical, civic, awareness (non-explicit)
            "education", "educational", "medical", "health", "biology", "science",
            "awareness", "history", "art", "culture", "news", "documentary", "nationality",
            "تعليم", "تعليمي", "تعليميه", "توعيه", "صحه", "طبي", "طبيه", "ثقافه",
            "ثقافي", "ثقافيه", "تاريخ", "وثائقي", "فن", "اخبار", "جنسيه", "الجنسيه"
        )

        private val EXPLICIT_AUDIO_CUES = setOf(
            "sexual moaning", "loud moaning", "moaning loudly", "sexual moans",
            "orgasm sound", "orgasm sounds", "porn audio", "explicit audio",
            "sex noises", "having sex", "explicit moan", "moaning sex",
            "اصوات جنسيه", "صوت جنسي", "اهات اباحيه", "اهات جنسيه",
            "انين جنسي", "صوت اباحي", "ممارسه الجنس", "اصوات سكس"
        )

        private val EXPLICIT_PHRASES = setOf(
            // English unambiguous explicit pornographic terms
            "porn", "porno", "pornography", "pornographic", "pornhub", "xvideos", "xnxx",
            "xhamster", "redtube", "onlyfans", "nsfw", "hentai", "rule34", "xxx",
            "sextape", "sextube", "sex video", "hardcore", "nudes vip", "watch nudes",
            "blowjob", "handjob", "boobs", "tits", "pussy", "cock", "dick",
            "vagina", "penis", "orgasm", "masturbate", "masturbation",
            "fetish", "bdsm", "milf", "camgirl", "stripper", "striptease",
            "slut", "whore", "incest", "gangbang", "creampie", "explicit sex",
            // Arabic unambiguous explicit pornographic terms (normalized; 'مثلي' removed — means 'like me'!)
            "سكس", "اباحي", "اباحيه", "افلام اباحيه", "مقطع اباحي", "بورن", "بورنو",
            "نيك", "ينيك", "منيك", "تنيك", "شرموطه", "شرموط", "قحبه", "عاهره",
            "زنا", "سحاق", "لواط", "ممحونه", "اثاره جنسيه", "مقاطع جنسيه", "افلام جنسيه",
            "مقطع جنسي", "فيديو جنسي", "صور عاريه", "مشاهد عري", "افلام سكس", "مقاطع سكس",
            "كس", "طيز", "زب", "بزاز", "صدر عاري", "للكبار فقط 18", "فيديو سكس"
        )

        // Context-sensitive words that should trigger deeper review (SUSPICIOUS) rather than instant explicit block
        private val CONTEXT_SENSITIVE_TERMS = setOf(
            "sex", "nude", "nudes", "nudity", "naked", "erotic",
            "عري", "عاري", "عاريه", "تعري", "جنس", "جنسي", "محن", "شهوه"
        )

        private val SUSPICIOUS_PHRASES = setOf(
            "18+", "+18", "adults only", "explicit content", "uncensored",
            "للكبار فقط", "غير خاضع للرقابه"
        )
    }
}
