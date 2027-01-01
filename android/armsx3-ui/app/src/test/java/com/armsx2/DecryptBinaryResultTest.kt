package com.armsx2

import com.armsx2.ui.settings.DecryptBinaryResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DecryptBinaryResultTest {
    @Test fun successHasNoMessage() {
        assertNull(DecryptBinaryResult.messageKey(0))
    }

    @Test fun everyFailureIsNamed() {
        assertEquals("decrypt.notSelf", DecryptBinaryResult.messageKey(1))
        assertEquals("decrypt.failed", DecryptBinaryResult.messageKey(2))
        assertEquals("decrypt.writeFailed", DecryptBinaryResult.messageKey(3))
        assertEquals("decrypt.inputUnreadable", DecryptBinaryResult.messageKey(4))
    }

    @Test fun olderCoreIsUnsupported() {
        assertEquals("decrypt.unsupported", DecryptBinaryResult.messageKey(-1))
        assertEquals("decrypt.unsupported", DecryptBinaryResult.messageKey(99))
    }

    @Test fun outputNameMatchesDesktop() {
        assertEquals("EBOOT.elf", DecryptBinaryResult.outputName("EBOOT.BIN"))
        assertEquals("game.elf", DecryptBinaryResult.outputName("game.sprx"))
        assertEquals("decrypted.elf", DecryptBinaryResult.outputName(".bin"))
        assertEquals("EBOOT.elf", DecryptBinaryResult.outputName("EBOOT"))
    }
}
