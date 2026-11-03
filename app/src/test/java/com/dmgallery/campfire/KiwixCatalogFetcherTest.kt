package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class KiwixCatalogFetcherTest {

    @Test
    fun testParseXmlFeedWithMeta4Link() {
        val opdsXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom" xmlns:opds="http://opds-spec.org/2010/catalog" xmlns:dcterms="http://purl.org/dc/terms/">
              <title>Kiwix OPDS Catalog</title>
              <entry>
                <id>urn:uuid:wikipedia_en_simple_all_nopic_2024-05</id>
                <title>Wikipedia Simple English</title>
                <summary>Simple English Wikipedia without images</summary>
                <dcterms:language>eng</dcterms:language>
                <link rel="http://opds-spec.org/acquisition" type="application/x-zim" href="https://download.kiwix.org/zim/wikipedia/wikipedia_en_simple_all_nopic_2024-05.zim.meta4" length="480000000"/>
              </entry>
            </feed>
        """.trimIndent()

        val results = mutableListOf<KiwixCatalogItem>()
        val method = KiwixCatalogFetcher::class.java.getDeclaredMethod("parseCatalogXml", String::class.java, MutableList::class.java)
        method.isAccessible = true
        method.invoke(KiwixCatalogFetcher, opdsXml, results)

        assertEquals(1, results.size)
        val item = results.first()
        assertEquals("Wikipedia Simple English", item.title)
        assertEquals(480000000L, item.sizeBytes)
        assertEquals("https://download.kiwix.org/zim/wikipedia/wikipedia_en_simple_all_nopic_2024-05.zim", item.downloadUrl)
        assertEquals("wikipedia_en_simple_all_nopic_2024-05.zim", item.fileName)
    }
}
