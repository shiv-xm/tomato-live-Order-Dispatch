/**
 * Signs a raw webhook JSON payload using Web Crypto HMAC-SHA256 in the exact format
 * expected by Tomato's WebhookSignatureVerifier: `t=<unix>,v1=<hex>`.
 */
export async function signWebhookPayload(secret: string, rawBody: string): Promise<{
  signatureHeader: string;
  timestamp: number;
}> {
  const timestamp = Math.floor(Date.now() / 1000);
  const signedContent = `${timestamp}.${rawBody}`;
  const encoder = new TextEncoder();

  const key = await crypto.subtle.importKey(
    'raw',
    encoder.encode(secret),
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign']
  );

  const signature = await crypto.subtle.sign('HMAC', key, encoder.encode(signedContent));
  const hex = Array.from(new Uint8Array(signature))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');

  return {
    signatureHeader: `t=${timestamp},v1=${hex}`,
    timestamp,
  };
}
