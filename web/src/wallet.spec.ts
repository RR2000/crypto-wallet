import { describe, expect, it } from 'vitest'
import { addressOf, decryptAll, encryptAll, fromMnemonic, fromPrivateKey, newAccount, openAll, parseWallet, sealAll, serializeWallet, slotAddress } from './wallet'

// public test phrase (Hardhat/Foundry): its first account is well known
const TEST_PHRASE = 'test test test test test test test test test test test junk'
const TEST_ADDRESS = '0xf39Fd6e51aad88F6F4ce6aB8827279cffFb92266'

describe('wallet', () => {
  it('reads the stored format and the empty one of a new user', () => {
    expect(parseWallet('[[],[],[]]')).toEqual({ keystores: [], names: [], inUse: 0 })
    expect(parseWallet(null)).toEqual({ keystores: [], names: [], inUse: 0 })
    const w = parseWallet(JSON.stringify([[{ address: 'f39fd6e51aad88f6f4ce6ab8827279cfffb92266' }], [''], 3]))
    expect(w.names).toEqual(['Account 1'])
    expect(w.inUse).toBe(0)
    expect(addressOf(w.keystores[0])).toBe(TEST_ADDRESS)
  })

  it('first access: a missing, empty, broken or half claim gives an empty wallet, never an error', () => {
    const empty = { keystores: [], names: [], inUse: 0 }
    for (const claim of [undefined, '', 'null', '{}', '[]', '[[]]', '[null,null,null]', 'not json', 42, {}, []]) {
      expect(parseWallet(claim)).toEqual(empty)
    }
    // after deleting the last account
    expect(parseWallet('[[],[],0]')).toEqual(empty)
  })

  it('derives the standard accounts from the mnemonic phrase', () => {
    expect(fromMnemonic(TEST_PHRASE, 0).address).toBe(TEST_ADDRESS)
    expect(fromMnemonic(`  ${TEST_PHRASE.toUpperCase()} `, 1).address).toBe('0x70997970C51812dc3A010C7d01b50e0d17dc79C8')
  })

  it('encrypts and decrypts with the password, and rejects the wrong one', async () => {
    const a = newAccount()
    const b = fromPrivateKey(fromMnemonic(TEST_PHRASE).privateKey.slice(2))
    const keystores = await encryptAll([a, b], 'right-password')
    const stored = parseWallet(serializeWallet({ keystores, names: ['one', 'two'], inUse: 1 }))
    expect(stored.inUse).toBe(1)
    expect(JSON.stringify(stored)).not.toContain(a.privateKey.slice(2))
    expect(await decryptAll(stored, 'right-password')).toEqual([a, b])
    await expect(decryptAll(stored, 'wrong-password')).rejects.toThrow()
  }, 30_000)

  it('with different passwords it opens what it can and never throws the locked ones away', async () => {
    const older = newAccount()
    const [ksOlder] = await encryptAll([older], 'old-password')
    const newer = newAccount()
    // after a forgotten password: an account from before and a new one with the new password
    const keystores = await sealAll([{ keystore: ksOlder }, { account: newer }], 'new-password')
    expect(keystores[0]).toBe(ksOlder)

    const slots = await openAll({ keystores, names: ['a', 'b'], inUse: 0 }, 'new-password')
    expect(slots[0].account).toBeUndefined()
    expect(slotAddress(slots[0])).toBe(older.address)
    expect(slots[1].account).toEqual(newer)

    const withOld = await openAll({ keystores, names: ['a', 'b'], inUse: 0 }, 'old-password')
    expect(withOld[0].account).toEqual(older)
  }, 30_000)
})
