import { createApp } from 'vue'
import { createPinia } from 'pinia'
import { ElDialog, ElIcon, ElPopover } from 'element-plus'
import 'element-plus/es/components/dialog/style/css'
import 'element-plus/es/components/icon/style/css'
import 'element-plus/es/components/popover/style/css'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'
import App from './App.vue'
import router from './router'
import './styles.css'
import './dark-theme.css'
import './design-refresh.css'
import './workbench.css'
import { bootTheme } from './theme'

bootTheme(router)
const app = createApp(App).use(createPinia()).use(router)
app.component('ElDialog', ElDialog)
app.component('ElIcon', ElIcon)
app.component('ElPopover', ElPopover)
app.mount('#app')
