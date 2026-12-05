package dev.payday;

import org.springframework.boot.SpringApplication;

public class TestPaydayBackendApplication {

	public static void main(String[] args) {
		SpringApplication.from(PaydayBackendApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
