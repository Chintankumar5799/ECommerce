package com.ecommerce.demo;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public class HashTest {
    @Test
    public void generateHash() {
        System.out.println("HASH_START");
        System.out.println(new BCryptPasswordEncoder().encode("Dummy@123"));
        System.out.println("HASH_END");
    }
}
