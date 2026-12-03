package br.com.ademar.kasko.data.connectivity

import br.com.ademar.kasko.domain.model.NetworkStatus
import br.com.ademar.kasko.domain.model.NetworkType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class NetworkStatusMapperTest {

    @Test
    fun `sem rede retorna NONE nao validada`() {
        assertEquals(NetworkStatus(NetworkType.NONE, false), NetworkStatusMapper.map(null as CapabilitiesSnapshot?))
    }

    @Test
    fun `wifi validado`() {
        val s = CapabilitiesSnapshot(wifi = true, internet = true, validated = true)
        assertEquals(NetworkStatus(NetworkType.WIFI, true), NetworkStatusMapper.map(s))
    }

    @Test
    fun `celular sem validacao`() {
        val s = CapabilitiesSnapshot(cellular = true, internet = true, validated = false)
        assertEquals(NetworkStatus(NetworkType.CELLULAR, false), NetworkStatusMapper.map(s))
    }

    @Test
    fun `wifi tem prioridade sobre celular`() {
        val s = CapabilitiesSnapshot(wifi = true, cellular = true, internet = true, validated = true)
        assertEquals(NetworkType.WIFI, NetworkStatusMapper.map(s).type)
    }

    @Test
    fun `ethernet e reportada como WIFI`() {
        val s = CapabilitiesSnapshot(ethernet = true, internet = true, validated = true)
        assertEquals(NetworkStatus(NetworkType.WIFI, true), NetworkStatusMapper.map(s))
    }

    @Test
    fun `outro transporte com internet e reportado como WIFI`() {
        val s = CapabilitiesSnapshot(otherTransport = true, internet = true, validated = true)
        assertEquals(NetworkStatus(NetworkType.WIFI, true), NetworkStatusMapper.map(s))
    }

    @Test
    fun `transporte desconhecido nunca e NONE validado`() {
        val s = CapabilitiesSnapshot(validated = true)
        assertEquals(NetworkStatus(NetworkType.NONE, false), NetworkStatusMapper.map(s))
    }

    @Test
    fun `NONE nunca tem validated true em todas as combinacoes`() {
        for (bits in 0 until (1 shl 6)) {
            val s = CapabilitiesSnapshot(
                wifi = bits and 1 != 0,
                cellular = bits and 2 != 0,
                ethernet = bits and 4 != 0,
                otherTransport = bits and 8 != 0,
                internet = bits and 16 != 0,
                validated = bits and 32 != 0,
            )
            val status = NetworkStatusMapper.map(s)
            if (status.type == NetworkType.NONE) assertFalse(status.validated, "combinação $s")
        }
    }
}
