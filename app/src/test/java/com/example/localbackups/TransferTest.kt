package com.example.localbackups
import org.junit.Test
import org.junit.Assert.*
class TransferTest {
    @Test fun estimate(){
        val meter=TransferMeter(2000)
        assertTrue(meter.update(0,0,"Test")!!.contains("Estimating"))
        Thread.sleep(850)
        val report=meter.update(1000,1000,"Test")!!
        assertTrue(report.startsWith("50%"))
        assertTrue(report.contains("finish"))
        assertTrue(meter.update(2000,1000,"Test")!!.startsWith("100%"))
    }
}
