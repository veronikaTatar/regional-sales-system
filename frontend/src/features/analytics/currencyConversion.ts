// Calculate in decimal integers and round once, to BYN cents (HALF_UP).
export function convertToByn(amount: string, rate: number, units: number): string | null {
  const normalized = amount.trim().replace(',', '.')
  if (!/^\d{1,12}(\.\d{1,2})?$/.test(normalized)
      || !Number.isFinite(rate) || rate <= 0 || !Number.isSafeInteger(units) || units <= 0) return null
  const [whole, fraction = ''] = normalized.split('.')
  const cents = BigInt(whole) * 100n + BigInt(fraction.padEnd(2, '0'))
  const rateInteger = BigInt(rate.toFixed(10).replace('.', ''))
  const denominator = 10n ** 10n * BigInt(units)
  const result = (cents * rateInteger * 2n + denominator) / (2n * denominator)
  return `${result / 100n}.${String(result % 100n).padStart(2, '0')}`
}
