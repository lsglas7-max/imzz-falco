import "server-only";

/** Sends an optional Discord webhook alert. Never includes the submitted password. */
export async function notifyAdminLoginAttempt(input: {
  username: string;
  success: boolean;
  ip: string;
}) {
  const raw = process.env.ADMIN_ALERT_WEBHOOK_URL;
  if (!raw) return;

  try {
    const url = new URL(raw);
    const allowedHosts = new Set(["discord.com", "discordapp.com"]);
    if (url.protocol !== "https:" || !allowedHosts.has(url.hostname) || !url.pathname.startsWith("/api/webhooks/")) return;

    const status = input.success ? "BERHASIL" : "GAGAL";
    const message = [
      "**VULKANX AGEN — Admin login alert**",
      `Status: **${status}**`,
      `Username: \`${input.username}\``,
      `IP: \`${input.ip}\``,
      `Waktu: ${new Date().toISOString()}`,
      "Password tidak dicatat atau dikirim."
    ].join("\n");

    await fetch(url, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ content: message, allowed_mentions: { parse: [] } }),
      signal: AbortSignal.timeout(2500)
    });
  } catch {
    // Notifications are best-effort and must not block authentication.
  }
}
