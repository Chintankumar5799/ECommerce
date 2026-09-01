package com.ecommerce.demo.auth.dto;

public class AppConstants {

     // #For 10 min
     public static final long SHORT_EXPIRATION = 6000000;
     // #For 7 day
     public static final long LONG_EXPIRATION = 362880000;

     // Buyer role
     public static final String ROLE_BUYER = "BUYER";
     public static final String ROLE_SELLER = "SELLER";
     public static final String ROLE_ADMIN = "ADMIN";

     public static final int MAX_CART_LIMIT = 10;

}
