package com.rohan.spend.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CategorizerTest {
    private fun txn(payee: String) = Txn(1, 0, 1_500_00, true, payee, payee.lowercase(), "1234", Channel.UPI, null, "", "VM-HDFCBK-S")
    private fun cat(payee: String) = Categorizer.auto(txn(payee))

    @Test fun shortWordsDoNotMatchInsideOtherNames() {
        assertEquals(Cat.PEOPLE, cat("Harsh Vardhan"))
        assertEquals(Cat.PEOPLE, cat("Chaitanya Rao"))
        assertEquals(Cat.PEOPLE, cat("Hubert Dsouza"))
        assertNotEquals(Cat.COMMUTE, cat("Coca Cola Store"))
        assertNotEquals(Cat.BILLS, cat("Delhi Public School"))
        assertNotEquals(Cat.TRAVEL, cat("Toyota Service"))
        assertNotEquals(Cat.SUBSCRIPTIONS, cat("Metal Works"))
        assertEquals(Cat.MEDICAL, cat("Metropolis Healthcare"))
        assertEquals(Cat.EATING_OUT, cat("Sunrise Hospitality"))
    }

    @Test fun realNamesStillMatch() {
        val want = mapOf(
            "Ola" to Cat.COMMUTE, "Olacabs" to Cat.COMMUTE, "Uber Systems" to Cat.COMMUTE, "Delhi Metro" to Cat.COMMUTE, "Indian Railways" to Cat.COMMUTE,
            "Lic Of India" to Cat.BILLS, "Dhan" to Cat.INVESTING, "Angel One" to Cat.INVESTING, "Meta Platforms" to Cat.SUBSCRIPTIONS, "Google Cloud" to Cat.SUBSCRIPTIONS,
            "Zepto" to Cat.GROCERIES, "Avenue Supermarts" to Cat.GROCERIES, "Swiggy" to Cat.FOOD_DELIVERY, "Swiggy Instamart" to Cat.GROCERIES,
            "City Medical Stores" to Cat.MEDICAL, "Cred Club" to Cat.CARD_BILL, "Lucky Bakery" to Cat.EATING_OUT, "Zudio Metro Mall" to Cat.SHOPPING,
        )
        assertEquals(want, want.keys.associateWith(::cat))
    }

    @Test fun shopsNamedAfterFamilyAreShops() {
        assertEquals(Cat.FAMILY, cat("Mom"))
        assertEquals(Cat.GROCERIES, cat("Mother Dairy"))
        assertEquals(Cat.EATING_OUT, cat("Papa Johns"))
        assertEquals(Cat.SHOPPING, cat("Maa Lakshmi Novelty"))
    }

    @Test fun saysWhenTheNameTellsNothing() {
        assertNull(Categorizer.byName(txn("Rahul Sharma")))
        assertEquals(Cat.GROCERIES, Categorizer.byName(txn("Zepto")))
    }
}
