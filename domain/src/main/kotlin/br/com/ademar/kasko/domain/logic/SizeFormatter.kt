package br.com.ademar.kasko.domain.logic

/**
 * Formata tamanhos de arquivo em pt-BR, base 1024 (Requisitos 12.9, 12.12).
 *
 * - bytes < 1 GiB: "N MB", sem casas decimais;
 * - bytes ≥ 1 GiB: "N,NN GB", duas casas decimais com vírgula.
 *
 * O arredondamento é "meia unidade para cima", feito em aritmética inteira, então o valor exibido
 * difere do real em no máximo meia unidade da última casa.
 */
object SizeFormatter {
    private const val MIB = 1L shl 20
    private const val GIB = 1L shl 30

    /** < 1 GiB: "N MB" (0 casas); ≥ 1 GiB: "N,NN GB" (2 casas, vírgula pt-BR). */
    fun format(bytes: Long): String {
        require(bytes >= 0) { "bytes deve ser >= 0: $bytes" }
        if (bytes < GIB) {
            val mb = (bytes + MIB / 2) / MIB
            return "$mb MB"
        }
        // Centésimos de GiB arredondados: (bytes * 100 + GIB/2) / GIB, sem estouro de Long.
        val whole = bytes / GIB
        val rem = bytes % GIB
        val hundredthsOfRem = (rem * 100 + GIB / 2) / GIB // rem < 2^30, rem*100 < 2^37
        val totalHundredths = whole * 100 + hundredthsOfRem
        val intPart = totalHundredths / 100
        val frac = totalHundredths % 100
        return "$intPart,${frac.toString().padStart(2, '0')} GB"
    }
}
