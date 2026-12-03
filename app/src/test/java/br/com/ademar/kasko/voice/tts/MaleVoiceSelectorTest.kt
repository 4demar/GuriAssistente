package br.com.ademar.kasko.voice.tts

import br.com.ademar.kasko.domain.voice.VoiceInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Validates: Requirements 4.1, 4.2, 4.3 */
class MaleVoiceSelectorTest {

    private val selector = MaleVoiceSelector()

    private val femaleLocal = VoiceInfo("pt-br-x-afs-local", "pt-BR")
    private val maleNetwork = VoiceInfo("pt-br-x-ptd-network", "pt-BR", isNetworkRequired = true)
    private val maleLocal = VoiceInfo("pt-br-x-ptd-local", "pt-BR")
    private val englishMale = VoiceInfo("en-us-x-male-local", "en-US", features = setOf("gender=male"))

    @Test
    fun `prefers offline male pt-BR voice`() {
        val result = selector.select(listOf(femaleLocal, maleNetwork, englishMale, maleLocal), defaultVoice = femaleLocal)

        assertEquals(VoiceSelection.Male(maleLocal), result)
    }

    @Test
    fun `identifies male voice by features`() {
        val byFeature = VoiceInfo("voz-1", "pt_BR", features = setOf("gender=male"))

        assertEquals(VoiceSelection.Male(byFeature), selector.select(listOf(femaleLocal, byFeature)))
    }

    @Test
    fun `female name does not match male marker`() {
        assertFalse(selector.isMale(VoiceInfo("pt-br-female-1", "pt-BR")))
        assertTrue(selector.isMale(VoiceInfo("pt-br-male-1", "pt-BR")))
    }

    @Test
    fun `falls back to default pt-BR voice when no male voice`() {
        val other = VoiceInfo("pt-br-x-pqs-local", "pt-BR")

        val result = selector.select(listOf(other, femaleLocal), defaultVoice = femaleLocal)

        assertEquals(VoiceSelection.DefaultFallback(femaleLocal), result)
    }

    @Test
    fun `chooses network male voice when no offline male exists`() {
        val result = selector.select(listOf(femaleLocal, maleNetwork), defaultVoice = femaleLocal)

        assertEquals(VoiceSelection.Male(maleNetwork), result)
    }

    @Test
    fun `only the default pt-BR voice installed is used as fallback`() {
        val result = selector.select(listOf(femaleLocal), defaultVoice = femaleLocal)

        assertEquals(VoiceSelection.DefaultFallback(femaleLocal), result)
    }

    @Test
    fun `non pt-BR default falls back to an offline pt-BR voice`() {
        val femaleNetwork = VoiceInfo("pt-br-x-afs-network", "pt-BR", isNetworkRequired = true)

        val result = selector.select(listOf(femaleNetwork, femaleLocal, englishMale), defaultVoice = englishMale)

        assertEquals(VoiceSelection.DefaultFallback(femaleLocal), result)
    }

    @Test
    fun `returns NoPtBrVoice when no voice is installed at all`() {
        assertEquals(VoiceSelection.NoPtBrVoice, selector.select(emptyList(), defaultVoice = null))
    }

    @Test
    fun `returns NoPtBrVoice when no pt-BR voice is installed`() {
        val result = selector.select(listOf(englishMale), defaultVoice = englishMale)

        assertEquals(VoiceSelection.NoPtBrVoice, result)
    }

    @Test
    fun `custom name markers are honored`() {
        val custom = MaleVoiceSelector(nameMarkers = listOf("kasko"))
        val voice = VoiceInfo("voz-kasko", "pt-BR")

        assertEquals(VoiceSelection.Male(voice), custom.select(listOf(femaleLocal, voice)))
    }
}
