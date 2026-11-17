<script setup lang="ts">
import { ref } from 'vue';
import { fetchRedeemInviteBenefit } from '@/service/api/auth';
import { useAuthStore } from '@/store/modules/auth';

const show = defineModel<boolean>('show', { required: true });
const auth = useAuthStore();
const code = ref('');
const loading = ref(false);
const granted = ref<{ llmTokens: number; embeddingTokens: number } | null>(null);

async function redeem() {
  if (!code.value.trim()) return;
  loading.value = true;
  const { data, error } = await fetchRedeemInviteBenefit(code.value.trim());
  loading.value = false;
  if (error || !data) return;
  code.value = '';
  granted.value = data;
  await auth.getUserInfo();
}
</script>

<template>
  <NModal v-model:show="show" preset="card" title="领取邀请福利" class="max-w-90vw w-420px">
    <NResult v-if="granted" status="success" title="领取成功">
      <template #footer>
        <p>对话与解析额度：{{ granted.llmTokens.toLocaleString() }} Token</p>
        <p>知识库额度：{{ granted.embeddingTokens.toLocaleString() }} Token</p>
        <NButton class="mt-4" @click="show = false">开始使用</NButton>
      </template>
    </NResult>
    <div v-else class="flex-col gap-4">
      <p>每个账号可领取一次邀请福利。</p>
      <NInput v-model:value="code" placeholder="请输入邀请码" :maxlength="64" @keyup.enter="redeem" />
      <NButton type="primary" :disabled="!code.trim()" :loading="loading" @click="redeem">领取福利</NButton>
    </div>
  </NModal>
</template>
