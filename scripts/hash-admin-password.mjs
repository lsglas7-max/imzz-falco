import { createInterface } from "node:readline/promises";
import { stdin, stdout } from "node:process";
import bcrypt from "bcryptjs";

const rl = createInterface({ input: stdin, output: stdout });
try {
  const password = await rl.question("Masukkan password admin untuk di-hash: ");
  if (password.length < 12) throw new Error("Password minimal 12 karakter.");
  const hash = await bcrypt.hash(password, 12);
  console.log("\nSalin hash ini ke ADMIN_PASSWORD_HASH di Vercel Environment Variables:\n");
  console.log(hash);
  console.log("\nPassword asli tidak ditulis ke file project.");
} catch (error) {
  console.error(error instanceof Error ? error.message : "Gagal membuat hash.");
  process.exitCode = 1;
} finally {
  rl.close();
}
