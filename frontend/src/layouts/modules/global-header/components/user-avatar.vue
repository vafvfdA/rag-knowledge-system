<script setup lang="ts">
import { computed, ref } from 'vue';
import type { VNode } from 'vue';
import { useAuthStore } from '@/store/modules/auth';
import { useRouterPush } from '@/hooks/common/router';
import { useSvgIcon } from '@/hooks/common/icon';
import { $t } from '@/locales';
import InviteBenefit from './invite-benefit.vue';

defineOptions({
  name: 'UserAvatar'
});

const authStore = useAuthStore();
const { routerPushByKey, toLogin } = useRouterPush();
const { SvgIconVNode } = useSvgIcon();

function loginOrRegister() {
  toLogin();
}

const showInviteBenefit = ref(false);

type DropdownKey = 'logout' | 'invite-benefit' | 'recharge';

type DropdownOption =
  | {
      key: DropdownKey;
      label: string;
      icon?: () => VNode;
    }
  | {
      type: 'divider';
      key: string;
    };

const options = computed(() => {
  const opts: DropdownOption[] = [
    {
      label: $t('common.logout'),
      key: 'logout',
      icon: SvgIconVNode({ icon: 'ph:sign-out', fontSize: 18 })
    }
  ];

  opts.unshift({ key: 'recharge', label: '余额充值', icon: SvgIconVNode({ icon: 'ph:wallet', fontSize: 18 }) });
  if (authStore.userInfo.inviteEligible) {
    opts.unshift({
      key: 'invite-benefit',
      label: '领取邀请福利',
      icon: SvgIconVNode({ icon: 'ph:gift', fontSize: 18 })
    });
  }
  return opts;
});

function logout() {
  window.$dialog?.info({
    title: $t('common.tip'),
    content: $t('common.logoutConfirm'),
    positiveText: $t('common.confirm'),
    negativeText: $t('common.cancel'),
    onPositiveClick: async () => {
      await authStore.logout();
    }
  });
}

function handleDropdown(key: DropdownKey) {
  if (key === 'invite-benefit') {
    showInviteBenefit.value = true;
  } else if (key === 'logout') {
    logout();
  } else {
    // If your other options are jumps from other routes, they will be directly supported here
    routerPushByKey(key);
  }
}
</script>

<template>
  <NButton v-if="!authStore.isLogin" quaternary @click="loginOrRegister">
    {{ $t('page.login.common.loginOrRegister') }}
  </NButton>
  <NDropdown v-else placement="bottom" trigger="click" :options="options" @select="handleDropdown">
    <div>
      <ButtonIcon>
        <SvgIcon icon="ph:user-circle" class="text-icon-large" />
        <span class="max-w-120px truncate text-16px font-medium lt-sm:max-w-80px">{{ authStore.displayName }}</span>
      </ButtonIcon>
    </div>
  </NDropdown>
  <InviteBenefit v-model:show="showInviteBenefit" />
</template>

<style scoped></style>
