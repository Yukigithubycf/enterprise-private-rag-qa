import { computed, reactive, ref } from 'vue';
import { useRoute } from 'vue-router';
import { defineStore } from 'pinia';
import { useLoading } from '@sa/hooks';
import { fetchGetUserInfo, fetchGuestLogin, fetchLogin, fetchLogout } from '@/service/api';
import { useRouterPush } from '@/hooks/common/router';
import { localStg } from '@/utils/storage';
import { SetupStoreId } from '@/enum';
import { $t } from '@/locales';
import { useRouteStore } from '../route';
import { useTabStore } from '../tab';
import { clearAuthStorage, getToken } from './shared';

export const useAuthStore = defineStore(SetupStoreId.Auth, () => {
  const route = useRoute();
  const routeStore = useRouteStore();
  const tabStore = useTabStore();
  const { toLogin, redirectFromLogin } = useRouterPush(false);
  const { loading: loginLoading, startLoading, endLoading } = useLoading();

  const token = ref(getToken());

  const userInfo: Api.Auth.UserInfo = reactive({
    id: 0,
    username: '',
    role: 'USER',
    orgTags: [],
    primaryOrg: ''
  });

  const isAdmin = computed(() => userInfo.role === 'ADMIN');

  /** is super role in static route */
  const isStaticSuper = computed(() => {
    const { VITE_AUTH_ROUTE_MODE, VITE_STATIC_SUPER_ROLE } = import.meta.env;

    return VITE_AUTH_ROUTE_MODE === 'static' && userInfo.role === VITE_STATIC_SUPER_ROLE;
  });

  /** Is login */
  const isGuest = computed(() => userInfo.role === 'GUEST');

  const isLogin = computed(() => Boolean(token.value));

  let autoAdminLoginTask: Promise<boolean> | null = null;

  async function performAutoAdminLogin() {
    if (token.value && userInfo.id && isAdmin.value) {
      return true;
    }

    const storedToken = getToken();

    if (storedToken && storedToken !== 'dev-admin-token') {
      const pass = await getUserInfo();

      if (pass && isAdmin.value) {
        token.value = storedToken;
        return true;
      }
    }

    // Remove stale credentials before calling the public login endpoint.
    clearAuthStorage();
    token.value = '';

    const username = import.meta.env.VITE_AUTO_ADMIN_USERNAME;
    const password = import.meta.env.VITE_AUTO_ADMIN_PASSWORD;

    if (!username || !password) {
      return false;
    }

    const { data: loginToken, error } = await fetchLogin(username, password);

    if (error || !loginToken) {
      return false;
    }

    return loginByToken(loginToken);
  }

  /** Sign in with the local administrator account and obtain a real JWT. */
  async function autoAdminLogin() {
    if (import.meta.env.VITE_AUTO_ADMIN_LOGIN !== 'Y') {
      return false;
    }

    if (!autoAdminLoginTask) {
      autoAdminLoginTask = performAutoAdminLogin().finally(() => {
        autoAdminLoginTask = null;
      });
    }

    return autoAdminLoginTask;
  }

  /** Guest login - auto-init without credentials */
  async function guestLogin() {
    const { data, error } = await fetchGuestLogin();
    if (!error && data) {
      localStg.set('token', data.token);
      localStg.set('isGuest', true);
      token.value = data.token;
      // Set guest user info without calling /users/me (guest not in DB)
      userInfo.id = -1;
      userInfo.username = 'guest';
      userInfo.role = 'GUEST';
      userInfo.orgTags = [];
      userInfo.primaryOrg = '';
      return true;
    }
    return false;
  }

  /** Auto-init: if token exists, load user info; otherwise auto-login as guest */
  async function initSession() {
    const hasToken = getToken();
    if (hasToken) {
      const pass = await getUserInfo();
      if (!pass) {
        // Token invalid but might be guest - try guest auto-login
        await guestLogin();
      }
    } else {
      await guestLogin();
    }
  }

  /** Reset auth store */
  async function resetStore() {
    const authStore = useAuthStore();

    recordUserId();

    clearAuthStorage();

    authStore.$reset();

    if (!route.meta.constant) {
      await toLogin();
    }

    tabStore.cacheTabs();
    routeStore.resetStore();
  }

  /** Record the user ID of the previous login session Used to compare with the current user ID on next login */
  function recordUserId() {
    if (!userInfo.id) {
      return;
    }

    // Store current user ID locally for next login comparison
    localStg.set('lastLoginUserId', userInfo.id);
  }

  /**
   * Check if current login user is different from previous login user If different, clear all tabs
   *
   * @returns {boolean} Whether to clear all tabs
   */
  function checkTabClear(): boolean {
    if (!userInfo.id) {
      return false;
    }

    const lastLoginUserId = localStg.get('lastLoginUserId');

    // Clear all tabs if current user is different from previous user
    if (!lastLoginUserId || lastLoginUserId !== userInfo.id) {
      localStg.remove('globalTabs');
      tabStore.clearTabs();

      localStg.remove('lastLoginUserId');
      return true;
    }

    localStg.remove('lastLoginUserId');
    return false;
  }

  /**
   * Login
   *
   * @param userName User name
   * @param password Password
   * @param [redirect=true] Whether to redirect after login. Default is `true`
   */
  async function login(userName: string, password: string, redirect = true) {
    startLoading();

    const { data: loginToken, error } = await fetchLogin(userName, password);

    if (!error) {
      const pass = await loginByToken(loginToken);

      if (pass) {
        // Check if the tab needs to be cleared
        const isClear = checkTabClear();
        let needRedirect = redirect;

        if (isClear) {
          // If the tab needs to be cleared,it means we don't need to redirect.
          needRedirect = false;
        }
        await redirectFromLogin(needRedirect);

        window.$notification?.success({
          title: $t('page.login.common.loginSuccess'),
          content: $t('page.login.common.welcomeBack', { userName: userInfo.username }),
          duration: 4500
        });
      }
    } else {
      resetStore();
    }

    endLoading();
  }

  async function loginByToken(loginToken: Api.Auth.LoginToken) {
    // 1. stored in the localStorage, the later requests need it in headers
    localStg.set('token', loginToken.token);
    localStg.set('refreshToken', loginToken.refreshToken);

    // 2. get user info
    const pass = await getUserInfo();

    if (pass) {
      token.value = loginToken.token;

      return true;
    }

    return false;
  }

  async function getUserInfo() {
    const { data: info, error } = await fetchGetUserInfo();

    if (!error) {
      // update store
      Object.assign(userInfo, info);

      return true;
    }

    return false;
  }

  async function initUserInfo() {
    const hasToken = getToken();

    if (hasToken) {
      const pass = await getUserInfo();

      if (!pass) {
        resetStore();
      }
    }
  }

  /** Set token (used for seamless token refresh) */
  function setToken(newToken: string) {
    token.value = newToken;
    localStg.set('token', newToken);
  }

  async function logout() {
    // Guest logout: clear session and go to login page
    if (isGuest.value) {
      clearAuthStorage();
      token.value = '';
      localStg.remove('isGuest');
      await useRouterPush(false).toLogin();
      return;
    }
    const { error } = await fetchLogout();
    if (!error) {
      resetStore();
      useKnowledgeBaseStore().$reset();
    }
  }

  return {
    token,
    userInfo,
    isStaticSuper,
    isLogin,
    isAdmin,
    isGuest,
    loginLoading,
    resetStore,
    login,
    logout,
    autoAdminLogin,
    guestLogin,
    initSession,
    initUserInfo,
    setToken
  };
});
