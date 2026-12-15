import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import UserLayout from '@/layouts/UserLayout.vue'
import AdminLayout from '@/layouts/AdminLayout.vue'

const routes = [
  {
    path: '/',
    component: UserLayout,
    children: [
      { path: '', name: 'Home', component: () => import('@/views/user/Home.vue') },
      { path: 'movies', name: 'Movies', component: () => import('@/views/user/MovieList.vue') },
      { path: 'coupons', name: 'CouponCenter', component: () => import('@/views/user/CouponCenter.vue') },
      { path: 'assistant', name: 'AiChat', component: () => import('@/views/user/AiChat.vue'), meta: { auth: true, title: 'AI 助手' } },
      { path: 'forum', name: 'Forum', component: () => import('@/views/user/ForumList.vue') },
      { path: 'forum/new', name: 'ForumNew', component: () => import('@/views/user/ForumNew.vue'), meta: { auth: true } },
      { path: 'forum/favorites', redirect: '/account/favorites?tab=posts' },
      { path: 'forum/:id', name: 'ForumDetail', component: () => import('@/views/user/ForumDetail.vue') },
      { path: 'u/:id', name: 'UserPublic', component: () => import('@/views/user/UserPublic.vue') },
      { path: 'detail/:id', name: 'MovieDetail', component: () => import('@/views/user/MovieDetail.vue') },
      { path: 'seat/:screeningId', name: 'SeatSelection', component: () => import('@/views/user/SeatSelection.vue'), meta: { auth: true } },
      { path: 'login', name: 'Login', component: () => import('@/views/user/Login.vue') },
      { path: 'register', name: 'Register', component: () => import('@/views/user/Register.vue') },
      { path: 'forgot-password', name: 'ForgotPassword', component: () => import('@/views/user/ForgotPassword.vue') },
      // 个人中心：资料 / 订单 / 收藏 / 观影记录统一入口
      {
        path: 'account',
        component: () => import('@/views/user/UserCenter.vue'),
        meta: { auth: true },
        redirect: '/account/profile',
        children: [
          { path: 'profile', name: 'AccountProfile', component: () => import('@/views/user/UserProfile.vue') },
          { path: 'orders', name: 'Orders', component: () => import('@/views/user/MyOrders.vue') },
          { path: 'coupons', name: 'AccountCoupons', component: () => import('@/views/user/MyCoupons.vue') },
          { path: 'notifications', name: 'AccountNotifications', component: () => import('@/views/user/Notifications.vue') },
          { path: 'favorites', name: 'Favorites', component: () => import('@/views/user/MyFavorites.vue') },
          { path: 'history', name: 'WatchHistory', component: () => import('@/views/user/WatchHistory.vue') },
        ],
      },
      // 旧链接兼容
      { path: 'orders', redirect: '/account/orders' },
      { path: 'favorites', redirect: '/account/favorites' },
      { path: 'profile', redirect: '/account/profile' },
      { path: 'history', redirect: '/account/history' },
    ],
  },
  {
    path: '/admin',
    component: AdminLayout,
    meta: { auth: true, admin: true },
    children: [
      { path: '', name: 'Dashboard', component: () => import('@/views/admin/Dashboard.vue'), meta: { title: '仪表盘' } },
      { path: 'movies/add', name: 'MovieAdd', component: () => import('@/views/admin/MovieAdd.vue'), meta: { title: '添加电影' } },
      { path: 'movies/edit/:id', name: 'MovieEdit', component: () => import('@/views/admin/MovieAdd.vue'), meta: { title: '编辑电影' } },
      { path: 'movies/list', name: 'MovieManage', component: () => import('@/views/admin/MovieManage.vue'), meta: { title: '电影管理' } },
      { path: 'movie-ai', name: 'MovieAi', component: () => import('@/views/admin/MovieAi.vue'), meta: { title: 'AI 一键上片' } },
      { path: 'screenings', name: 'ScreeningManage', component: () => import('@/views/admin/ScreeningManage.vue'), meta: { title: '场次管理' } },
      { path: 'posters', name: 'PosterManage', component: () => import('@/views/admin/PosterManage.vue'), meta: { title: '海报管理' } },
      { path: 'orders', name: 'OrderManage', component: () => import('@/views/admin/OrderManage.vue'), meta: { title: '订单管理' } },
      { path: 'invoices', name: 'InvoiceManage', component: () => import('@/views/admin/InvoiceManage.vue'), meta: { title: '发票管理' } },
      { path: 'users', name: 'UserManage', component: () => import('@/views/admin/UserManage.vue'), meta: { title: '用户管理' } },
      { path: 'logs', name: 'OperationLogs', component: () => import('@/views/admin/OperationLogs.vue'), meta: { auth: true, admin: true, title: '操作日志' } },
      { path: 'ai-ops', name: 'AiDashboard', component: () => import('@/views/admin/AiDashboard.vue'), meta: { title: 'AI 看板' } },
      { path: 'ai', name: 'AiConfig', component: () => import('@/views/admin/AiConfig.vue'), meta: { auth: true, admin: true, title: 'AI 配置' } },
      ],
  },
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL || '/'),
  routes,
  scrollBehavior(to, from, savedPosition) {
    // 始终滚动到顶部
    return { top: 0, left: 0 }
  },
})

router.beforeEach(async (to, from, next) => {
  const auth = useAuthStore()
  const needsAuth = to.meta.auth || to.meta.admin
  if (needsAuth && !auth.user) {
    await auth.fetchMe()
  }
  if (to.meta.admin && auth.user) {
    await auth.fetchMe()
  }
  if (to.meta.auth && !auth.user) {
    return next('/login')
  }
  if (to.meta.admin && !auth.isAdmin) {
    return next('/')
  }
  next()
})

export default router
