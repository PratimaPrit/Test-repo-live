package com.tomato.common;

import java.math.*;

public final class Money {
    private Money(){}
    public static long paise(Object amount){try{var n=new BigDecimal(amount.toString());long value=n.movePointRight(2).longValueExact();if(value<=0||value>10_000_000)throw new ArithmeticException();return value;}catch(Exception e){throw new ApiException(400,"INVALID_AMOUNT","Amount must be positive INR with at most two decimal places and at most 100000 rupees.");}}
    public static BigDecimal rupees(Object paise){return BigDecimal.valueOf(((Number)paise).longValue(),2);}
}
