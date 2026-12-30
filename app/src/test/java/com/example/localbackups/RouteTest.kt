package com.example.localbackups
import org.junit.Test
import org.junit.Assert.*
class RouteTest {
    @Test fun optIn() {
        val home="192.168.2.3"
        val remote="100.64.2.3"
        for(wifi in listOf(false,true)) for(vpn in listOf(false,true)) for(data in listOf(false,true)) {
            val fallback=if(wifi) home else null
            assertEquals(fallback,selectRoute(home,"",wifi,vpn,data))
            assertEquals(if(vpn && (wifi || data))remote else fallback,selectRoute(home,remote,wifi,vpn,data))
        }
        for(bad in listOf("100.63.0.1","100.128.0.1","100.100.999.1","example.com","100.90.0.1:8765"))
            assertNull(selectRoute(home,bad,false,true,true))
        assertTrue(tailIP("100.127.255.255"))
    }
}
