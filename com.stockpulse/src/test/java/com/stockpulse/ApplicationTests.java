package com.stockpulse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "stockpulse.worker.enabled=false")
class ApplicationTests {

	@Test
	void contextLoads() {
	}

}
