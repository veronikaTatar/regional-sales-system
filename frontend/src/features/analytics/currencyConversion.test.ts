import { expect, it } from 'vitest'
import { convertToByn } from './currencyConversion'

it('converts currency amounts including rates for 100 units', () => {
  expect(convertToByn('100', 3.25, 1)).toBe('325.00')
  expect(convertToByn('1000,50', 3.4567, 100)).toBe('34.58')
})

it('rounds half a kopeck up without binary floating point errors', () => {
  expect(convertToByn('1', 1.005, 1)).toBe('1.01')
  expect(convertToByn('999999999999.99', 3.4567, 100)).toBe('34567000000.00')
})

it('rejects invalid amounts and permits zero', () => {
  for (const amount of ['', '-1', 'abc', '1.234', '1e3', '1000000000000']) {
    expect(convertToByn(amount, 3, 1)).toBeNull()
  }
  expect(convertToByn('0', 3, 1)).toBe('0.00')
  expect(convertToByn('1', 3, 0)).toBeNull()
})
