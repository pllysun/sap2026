import './issue57-missing-build-probe.js'
import { createApp } from 'vue'
import { createPinia } from 'pinia'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'
import 'element-plus/es/components/loading/style/css'
import {
  ArrowDown, ArrowRight, ArrowUp, Calendar, Cellphone, ChatDotRound, Close,
  DataAnalysis, Document, Download, Expand, Fold, FolderOpened, InfoFilled,
  Lock, Message, Notebook, Odometer, Picture, Plus, Promotion, Reading,
  Refresh, Search, Setting, Switch, SwitchButton, TrendCharts, Upload, User,
  UserFilled, Wallet
} from '@element-plus/icons-vue'
import App from './App.vue'
import router from './router'
import './styles/index.css'

const app = createApp(App)
// 旧模板包含字符串图标名，保留这些按名称使用的组件。
const icons = {
  ArrowDown, ArrowRight, ArrowUp, Calendar, Cellphone, ChatDotRound, Close,
  DataAnalysis, Document, Download, Expand, Fold, FolderOpened, InfoFilled,
  Lock, Message, Notebook, Odometer, Picture, Plus, Promotion, Reading,
  Refresh, Search, Setting, Switch, SwitchButton, TrendCharts, Upload, User,
  UserFilled, Wallet
}
for (const [key, component] of Object.entries(icons)) app.component(key, component)

app.use(createPinia())
app.use(router)
app.mount('#app')
