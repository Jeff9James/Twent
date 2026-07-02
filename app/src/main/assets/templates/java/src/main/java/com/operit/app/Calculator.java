package com.operit.app;

/**
 */
public class Calculator {
    
    /**
     */
    public int add(int a, int b) {
        return a + b;
    }
    
    /**
     */
    public int subtract(int a, int b) {
        return a - b;
    }
    
    /**
     */
    public int multiply(int a, int b) {
        return a * b;
    }
    
    /**
     */
    public double divide(int a, int b) {
        if (b == 0) {
            throw new ArithmeticException("notcanfor0");
        }
        return (double) a / b;
    }
    
    /**
     */
    public int sum(int[] numbers) {
        int total = 0;
        for (int num : numbers) {
            total += num;
        }
        return total;
    }
}
