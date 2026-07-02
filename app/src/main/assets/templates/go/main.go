package main

import (
	"fmt"
	"strings"
)

func main() {
	fmt.Println("🚀 to Operit Go item！")
	fmt.Println(strings.Repeat("=", 50))
	fmt.Println("yes Go itemtemplate，canwith：")
	fmt.Println("  ✨ andcompile Go code")
	fmt.Println("  📦 using go mod dependent")
	fmt.Println("  ⚡  Go concurrencyfeature")
	fmt.Println(strings.Repeat("=", 50))

	greeting := "Hello from Operit!"
	fmt.Printf("\n%s\n\n", greeting)
	
	numbers := []int{1, 2, 3, 4, 5}
	sum := 0
	for _, num := range numbers {
		sum += num
	}
	fmt.Printf("array %v andyes: %d\n", numbers, sum)
	
	fmt.Println("\n✅ programsuccess！")
	fmt.Println("💡 ： main.go fileback go run main.go")
}
