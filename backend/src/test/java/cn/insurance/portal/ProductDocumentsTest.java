package cn.insurance.portal;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductDocumentsTest {
    @Test
    void productThreeUsesProductOneDemoMaterials() {
        assertFalse(ProductDocuments.welcomeForProduct("1").isEmpty());
        assertFalse(ProductDocuments.forProduct("1").isEmpty());
        assertEquals(ProductDocuments.welcomeForProduct("1"), ProductDocuments.welcomeForProduct("3"));
        assertEquals(ProductDocuments.forProduct("1"), ProductDocuments.forProduct("3"));
        assertTrue(ProductDocuments.welcomeForProduct("2").isEmpty());
        assertTrue(ProductDocuments.forProduct("2").isEmpty());
    }
}
