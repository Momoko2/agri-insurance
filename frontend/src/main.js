import { createApp } from 'vue'
import App from './App.vue'
import Completion from './Completion.vue'
import './prototype.css'
import './style.css'
const legacyPaths = { '/': '/m/product/detail', '/apply': '/m/order/apply', '/payment-success': '/m/order/payment-success', '/policy': '/m/policy/detail' }
if (legacyPaths[location.pathname]) history.replaceState(history.state, '', legacyPaths[location.pathname] + location.search + location.hash)

createApp(['/m/order/payment-success', '/m/policy/detail'].includes(location.pathname) ? Completion : App).mount('#app')
