import { createApp } from 'vue';
import ArcoVue from '@arco-design/web-vue';
import ArcoVueIcon from '@arco-design/web-vue/es/icon';
import globalComponents from '@/components';
import permission from '@/directives/permission';
import router from './router';
import store from './store';
import i18n from './locale';
import App from './App.vue';
import '@/assets/style/global.less';

const app = createApp(App);

app.use(ArcoVue, {});
app.use(ArcoVueIcon);

app.use(router);
app.use(store);
app.use(i18n);
app.use(globalComponents);

// 元素级权限指令 v-permission（按后端权限点显隐）
app.directive('permission', permission);

app.mount('#app');
