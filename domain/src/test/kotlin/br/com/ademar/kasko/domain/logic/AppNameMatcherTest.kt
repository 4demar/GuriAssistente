package br.com.ademar.kasko.domain.logic

import br.com.ademar.kasko.domain.model.InstalledApp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AppNameMatcherTest {

    private fun app(label: String) = InstalledApp(label, "pkg.${label.hashCode()}")

    private val apps = listOf(
        app("Câmera"),
        app("Câmera Pro"),
        app("WhatsApp"),
        app("WhatsApp Business"),
        app("Spotify"),
        app("Configurações"),
    )

    @Test
    fun `igualdade normalizada ignora acentos, maiusculas e espacos nas extremidades`() {
        assertEquals(AppMatch.Single(apps[0]), AppNameMatcher.match("  CAMERA ", apps))
        assertEquals(AppMatch.Single(apps[2]), AppNameMatcher.match("whatsapp", apps))
    }

    @Test
    fun `sem igual, um unico rotulo que contem o nome e Single`() {
        assertEquals(AppMatch.Single(apps[4]), AppNameMatcher.match("spot", apps))
        assertEquals(AppMatch.Single(apps[5]), AppNameMatcher.match("configuracoes", apps))
    }

    @Test
    fun `sem igual, varios rotulos que contem o nome e Ambiguous em ordem alfabetica`() {
        assertEquals(
            AppMatch.Ambiguous(listOf("WhatsApp", "WhatsApp Business")),
            AppNameMatcher.match("whats", apps),
        )
    }

    @Test
    fun `varios rotulos iguais sao Ambiguous`() {
        val dup = listOf(app("Notas"), InstalledApp("notas", "outro.pkg"))
        assertEquals(AppMatch.Ambiguous(listOf("notas", "Notas").sortedWith(AppNameMatcher.ALPHABETICAL)),
            AppNameMatcher.match("Notas", dup))
    }

    @Test
    fun `Ambiguous limita a 5 candidatos em ordem alfabetica`() {
        val many = listOf("Jogo F", "Jogo B", "Jogo E", "Jogo A", "Jogo D", "Jogo C", "Jogo G").map(::app)
        assertEquals(
            AppMatch.Ambiguous(listOf("Jogo A", "Jogo B", "Jogo C", "Jogo D", "Jogo E")),
            AppNameMatcher.match("jogo", many),
        )
    }

    @Test
    fun `nenhum correspondente retorna NotFound com o nome procurado`() {
        assertEquals(AppMatch.NotFound("Telegram"), AppNameMatcher.match(" Telegram ", apps))
        assertEquals(AppMatch.NotFound("Câmera"), AppNameMatcher.match("Câmera", emptyList()))
    }

    @Test
    fun `nome vazio retorna NotFound`() {
        assertEquals(AppMatch.NotFound(""), AppNameMatcher.match("   ", apps))
    }
}
