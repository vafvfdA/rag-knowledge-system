<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import { fetchWechatChallenge, fetchWechatConfig, fetchWechatExchange, fetchWechatStatus } from '@/service/api/auth';
import type { WechatChallenge } from '@/service/api/auth';
import { useAuthStore } from '@/store/modules/auth';
import { useRouterPush } from '@/hooks/common/router';

const auth = useAuthStore();
const { toggleLoginModule } = useRouterPush();
const challenge = ref<WechatChallenge | null>(null);
const loading = ref(false);
const errorMessage = ref('');
const secondsLeft = ref(0);
const remainingTime = computed(
  () =>
    `${Math.floor(secondsLeft.value / 60)
      .toString()
      .padStart(2, '0')}:${(secondsLeft.value % 60).toString().padStart(2, '0')}`
);
let timer: ReturnType<typeof setTimeout> | undefined;
let generation = 0;
let expiresAt = 0;

function stop() {
  generation += 1;
  clearTimeout(timer);
}

async function refresh() {
  stop();
  const current = generation;
  challenge.value = null;
  errorMessage.value = '';
  loading.value = true;
  const config = await fetchWechatConfig();
  if (current !== generation) return;
  if (config.error || !config.data?.enabled) {
    errorMessage.value = '扫码登录暂不可用，请使用账号密码登录或稍后重试';
    loading.value = false;
    return;
  }
  const result = await fetchWechatChallenge();
  if (current !== generation) return;
  loading.value = false;
  if (result.error || !result.data) {
    errorMessage.value = '二维码获取失败，请刷新重试';
    return;
  }
  challenge.value = result.data;
  secondsLeft.value = result.data.expiresIn;
  expiresAt = Date.now() + result.data.expiresIn * 1000;
  timer = setTimeout(() => poll(current), 1500);
}

async function poll(current: number) {
  if (current !== generation || !challenge.value) return;
  secondsLeft.value = Math.max(0, Math.ceil((expiresAt - Date.now()) / 1000));
  if (!secondsLeft.value) {
    errorMessage.value = '二维码已过期，请刷新';
    return;
  }
  const { challengeId, pollToken } = challenge.value;
  const result = await fetchWechatStatus(challengeId, pollToken);
  if (current !== generation) return;
  if (result.error || !result.data) {
    errorMessage.value = '登录状态获取失败，请刷新重试';
    return;
  }
  if (result.data.status === 'CONFIRMED') {
    loading.value = true;
    const exchanged = await fetchWechatExchange(challengeId, pollToken);
    if (current !== generation) return;
    if (exchanged.data && !exchanged.error && (await auth.completeWechatLogin(exchanged.data))) return;
    loading.value = false;
    errorMessage.value = '登录未完成，请重新扫码';
    return;
  }
  if (result.data.status !== 'PENDING') {
    errorMessage.value = '二维码已失效，请刷新';
    return;
  }
  timer = setTimeout(() => poll(current), 1500);
}

onMounted(refresh);
onBeforeUnmount(stop);
</script>

<template>
  <div class="wechat-login">
    <div class="qr-frame" :aria-busy="loading">
      <NSpin :show="loading" size="medium">
        <div class="qr-content">
          <div v-if="errorMessage" class="qr-error" role="status">
            <icon-mdi:qrcode-remove class="qr-error-icon" />
            <p>{{ errorMessage }}</p>
            <NButton size="small" secondary type="primary" @click="refresh">刷新二维码</NButton>
          </div>
          <img v-else-if="challenge" :src="challenge.qrImageDataUrl" alt="微信登录二维码" width="200" height="200" />
          <span v-else class="qr-placeholder">正在准备二维码</span>
        </div>
      </NSpin>
    </div>
    <div class="qr-status">
      <template v-if="challenge && !errorMessage">
        <span class="status-dot"></span>
        <span>{{ loading ? '正在登录' : '等待微信扫码' }}</span>
        <span class="qr-countdown" aria-label="二维码剩余有效时间">{{ remainingTime }}</span>
      </template>
      <span v-else>{{ loading ? '正在连接微信' : '也可以使用下方的密码登录' }}</span>
    </div>
    <p class="signup-note">首次扫码自动注册，无需邀请码</p>
    <div class="login-method-divider">
      <span></span>
      其他登录方式
      <span></span>
    </div>
    <NButton class="password-login-button" block size="large" @click="toggleLoginModule('pwd-login')">
      <template #icon><icon-heroicons:user-circle /></template>
      账号密码登录
    </NButton>
    <p class="benefit-note">登录后可充值，或使用邀请码领取福利</p>
  </div>
</template>

<style scoped>
.wechat-login {
  display: flex;
  flex-direction: column;
  align-items: center;
}
.qr-frame {
  padding: 14px;
  border: 1px solid #e9e7f0;
  border-radius: 16px;
  background: #fff;
  box-shadow: 0 4px 20px #30295405;
}
.qr-content {
  width: 200px;
  height: 200px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.qr-content img {
  width: 200px;
  height: 200px;
  display: block;
}
.qr-error {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 13px;
  padding: 12px;
  text-align: center;
}
.qr-error-icon {
  font-size: 34px;
  color: #9d96b3;
}
.qr-error p {
  color: #858094;
  font-size: 12px;
  line-height: 1.7;
}
.qr-placeholder {
  font-size: 12px;
  color: #a5a0b3;
}
.qr-status {
  min-height: 22px;
  margin-top: 17px;
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 12px;
  color: var(--login-muted);
}
.status-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #54a981;
}
.qr-countdown {
  margin-left: 3px;
  padding-left: 10px;
  border-left: 1px solid var(--login-border);
  color: var(--login-muted);
  font-variant-numeric: tabular-nums;
  font-size: 11px;
}
.signup-note {
  color: var(--login-muted);
  font-size: 12px;
  margin-top: 9px;
}
.login-method-divider {
  display: flex;
  width: 100%;
  align-items: center;
  gap: 12px;
  color: var(--login-muted);
  font-size: 11px;
  margin: 25px 0 16px;
}
.login-method-divider > span {
  height: 1px;
  background: var(--login-border);
  flex: 1;
}
.password-login-button {
  border-radius: 10px;
  font-size: 13px;
  --n-border: 1px solid var(--login-border) !important;
}
.benefit-note {
  font-size: 11px;
  color: var(--login-muted);
  margin-top: 18px;
  text-align: center;
}
</style>
