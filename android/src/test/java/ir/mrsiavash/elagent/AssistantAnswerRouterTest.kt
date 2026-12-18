package ir.mrsiavash.elagent

import org.junit.Assert.*
import org.junit.Test

class AssistantAnswerRouterTest {
    private class FakeProvider(
        override val id: FreeProviderId,
        private val response: () -> String
    ) : AssistantAnswerProvider {
        override val model = "test-model"
        var systemPromptSeen: String? = null
        var userPromptSeen: String? = null

        override fun answer(systemPrompt: String, userPrompt: String): String {
            systemPromptSeen = systemPrompt
            userPromptSeen = userPrompt
            return response()
        }
    }

    @Test fun returnsPlainTextAnswerAndProviderMetadata() {
        val provider = FakeProvider(FreeProviderId.GEMINI) { "پایتون یک زبان برنامه‌نویسی است." }
        val result = FreeAssistantAnswerRouter(providersOverride = listOf(provider)).answer("پایتون چیه")

        assertEquals("پایتون یک زبان برنامه‌نویسی است.", result.text)
        assertEquals(FreeProviderId.GEMINI, result.provider)
        assertEquals("test-model", result.model)
        assertTrue(provider.systemPromptSeen!!.contains("You are Sia"))
        assertTrue(provider.systemPromptSeen!!.contains("Never output shell commands"))
        assertTrue(provider.userPromptSeen!!.contains("پایتون چیه"))
    }

    @Test fun keepsOnlyShortInMemoryContextForFollowUpQuestions() {
        var count = 0
        val provider = FakeProvider(FreeProviderId.GEMINI) {
            count++
            if (count == 1) "پایتون زبان برنامه‌نویسی است." else "برای شروع، متغیرها را یاد بگیر."
        }
        val router = FreeAssistantAnswerRouter(providersOverride = listOf(provider))

        router.answer("پایتون چیه")
        router.answer("از کجا شروع کنم؟")
        assertTrue(provider.userPromptSeen!!.contains("کاربر: پایتون چیه"))
        assertTrue(provider.userPromptSeen!!.contains("سیا: پایتون زبان برنامه‌نویسی است."))

        router.clearConversation()
        router.answer("از کجا شروع کنم؟")
        assertFalse(provider.userPromptSeen!!.contains("پایتون چیه"))
    }

    @Test fun fallsBackWhenFirstProviderFails() {
        val first = FakeProvider(FreeProviderId.GEMINI) {
            throw ProviderRequestException(FreeProviderId.GEMINI, ProviderFailureKind.TEMPORARY, "temporary")
        }
        val second = FakeProvider(FreeProviderId.OPENROUTER) { "پاسخ جایگزین" }

        val result = FreeAssistantAnswerRouter(providersOverride = listOf(first, second)).answer("سؤال")

        assertEquals("پاسخ جایگزین", result.text)
        assertEquals(FreeProviderId.OPENROUTER, result.provider)
    }

    @Test fun rejectsBlankAndOversizedQuestionsBeforeProviderCall() {
        val provider = FakeProvider(FreeProviderId.GEMINI) { "answer" }
        val router = FreeAssistantAnswerRouter(providersOverride = listOf(provider))

        assertThrows(IllegalArgumentException::class.java) { router.answer("   ") }
        assertThrows(IllegalArgumentException::class.java) {
            router.answer("x".repeat(FreeAssistantAnswerRouter.MAX_QUESTION_CHARS + 1))
        }
        assertNull(provider.userPromptSeen)
    }

    @Test fun reportsMissingApiProviderClearly() {
        val error = assertThrows(NoAssistantAnswerAvailableException::class.java) {
            FreeAssistantAnswerRouter(providersOverride = emptyList()).answer("پایتون چیه")
        }
        assertTrue(error.message!!.contains("کلید API"))
    }

    @Test fun chatCompletionTextParserRejectsMissingContent() {
        val error = assertThrows(ProviderRequestException::class.java) {
            ProviderHttp.parseChatCompletionText(
                FreeProviderId.OPENROUTER,
                """{"choices":[{"finish_reason":"stop","message":{"content":""}}]}"""
            )
        }
        assertEquals(ProviderFailureKind.INVALID_RESPONSE, error.kind)
    }
}
