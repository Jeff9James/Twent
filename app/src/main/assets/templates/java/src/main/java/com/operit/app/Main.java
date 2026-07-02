package com.operit.app;

/**
 */
public class Main {
    public static void main(String[] args) {
        System.out.println("🚀 to Operit Java item！");
        System.out.println("=".repeat(50));
        System.out.println("yes Gradle Java item，canwith：");
        System.out.println("  ✨ andcompile Java code");
        System.out.println("  📦 using Gradle dependent");
        System.out.println("  🏗️ buildand Java app");
        System.out.println("  🧪 andsimpletest");
        System.out.println("=".repeat(50));
        
        Calculator calc = new Calculator();
        int result = calc.add(5, 3);
        System.out.println("\n: 5 + 3 = " + result);
        
        int[] numbers = {1, 2, 3, 4, 5};
        int sum = calc.sum(numbers);
        System.out.println("arrayand: " + sum + "\n");
        
        System.out.println("✅ programsuccess！");
    }
}
