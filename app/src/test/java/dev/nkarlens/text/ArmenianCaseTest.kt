package dev.nkarlens.text

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArmenianCaseTest {
    @Test fun allCapsLabel() { assertTrue(ArmenianCase.isAllCaps("ՀԱՍՏԱՏՎԱԾ Է")) }
    @Test fun mixedCaseProse() { assertFalse(ArmenianCase.isAllCaps("Նա գնեց խնձոր")) }
    @Test fun mostlyCapsWithStrayLowercase() { assertTrue(ArmenianCase.isAllCaps("ՆՈՐ ՆՈՐՔ ԹԱՂԱՄԱՍ ԳայԻ 16")) } // 16/18 = 0.89
    @Test fun boundaryThreeLettersIsCaps() { assertTrue(ArmenianCase.isAllCaps("ԱԱՀ")) } // ровно 3 заглавные — граница >=3
    @Test fun twoLettersNotCaps() { assertFalse(ArmenianCase.isAllCaps("ԱԱ")) }
    @Test fun digitsIgnored() { assertFalse(ArmenianCase.isAllCaps("15 219")) }
}
