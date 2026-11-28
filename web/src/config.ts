// Web app configuration: the authorization server lives on /auth of the same origin,
// the Ethereum network is chosen at build time (default: Sepolia, the public test network).
const ORIGIN = typeof window === 'undefined' ? 'http://127.0.0.1:5173' : window.location.origin
export const AUTH_URL = `${ORIGIN}/auth`
export const CLIENT_ID = 'wallet-web'

export const RPC_URL: string = import.meta.env.VITE_RPC_URL ?? 'https://ethereum-sepolia-rpc.publicnode.com'
export const NETWORK_NAME: string = import.meta.env.VITE_NETWORK_NAME ?? 'Sepolia (test network)'
export const EXPLORER_URL: string = import.meta.env.VITE_EXPLORER_URL ?? 'https://sepolia.etherscan.io/address/'
export const FAUCET_URL: string = import.meta.env.VITE_FAUCET_URL ?? 'https://sepolia-faucet.pk910.de/'

export const REPO_URL = 'https://github.com/RR2000/crypto-wallet'
export const THESIS_URL = 'https://github.com/RR2000/RR2000/blob/main/Rondinella-Raoul-Thesis.pdf'
