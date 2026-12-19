package io.github.gajjela521.emvreader.emv

import io.github.gajjela521.emvreader.decode.DecodedField
import io.github.gajjela521.emvreader.decode.EmvBitfieldDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Decodes many TLV fields concurrently.
 *
 * Decoding is CPU-bound and independent per field, so it fans out across
 * [Dispatchers.Default] and joins the results. This is the correct place for
 * parallelism in this app.
 *
 * Reading the card itself is NOT parallelised: the ISO 7816 APDU channel is
 * serial — one command to one card at a time — so concurrent card I/O would
 * corrupt the exchange. See [EmvReader].
 */
class EmvDecodingService {

    suspend fun decode(tlvs: List<Tlv>): List<DecodedField> = coroutineScope {
        tlvs
            .map { tlv -> async(Dispatchers.Default) { EmvBitfieldDecoder.decode(tlv.tag, tlv.value) } }
            .awaitAll()
            .filterNotNull()
    }
}
