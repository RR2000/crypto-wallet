import { createRouter, createWebHistory } from 'vue-router'
import AccountPage from './pages/AccountPage.vue'
import CallbackPage from './pages/CallbackPage.vue'
import DemoPage from './pages/DemoPage.vue'
import HomePage from './pages/HomePage.vue'
import WalletPage from './pages/WalletPage.vue'

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', component: HomePage },
    { path: '/wallet', component: WalletPage, meta: { auth: true } },
    { path: '/account', component: AccountPage, meta: { auth: true } },
    { path: '/callback', component: CallbackPage },
    { path: '/demo', component: DemoPage },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
  // links with an #anchor (e.g. "Forgot password" on the Account page) lead to the right card
  scrollBehavior: (to, _from, saved) => saved ?? (to.hash ? { el: to.hash, behavior: 'smooth' } : { top: 0 }),
})
