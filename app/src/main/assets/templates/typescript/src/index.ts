console.log('🚀 to Operit TypeScript item！');
console.log('='.repeat(50));
console.log('yes TypeScript itemtemplate，canwith：');
console.log('  ✨ typesafe TypeScript code');
console.log('  📦 using pnpm dependent');
console.log('  🔄 using tsc watch actuallywhencompile');
console.log('='.repeat(50));

interface User {
  name: string;
  age: number;
}

const greeting: string = "Hello from Operit!";
console.log(`\n${greeting}\n`);

const user: User = {
  name: "Operit User",
  age: 25
};
console.log(`userinformation: ${user.name}, year: ${user.age}`);

const numbers: number[] = [1, 2, 3, 4, 5];
const sum: number = numbers.reduce((acc, num) => acc + num, 0);
console.log(`array [${numbers}] andyes: ${sum}`);

console.log('\n✅ programsuccess！');
console.log('💡 ： src/index.ts back pnpm build newcompile');
