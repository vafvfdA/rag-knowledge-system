<script setup lang="ts">
import type { DataTableColumns } from 'naive-ui';
import { request } from '@/service/request';
type Charge = {
  id: string;
  operation: string;
  pages: number;
  requests: number | null;
  referenceLabel: string | null;
  inputTokens: number;
  outputTokens: number;
  amountCny: number;
  chargedLlmTokens: number;
  tokensPerCny: number;
  createdAt: string;
  fileMd5: string;
  settled: boolean;
};
const rows = ref<Charge[]>([]);
const page = ref(1);
const total = ref(0);
const loading = ref(false);
const pending = ref<{ id: string; operation: string; state: string; createdAt: string }[]>([]);
const operationLabels: Record<string, string> = {
  OCR: 'OCR 识字',
  VISION: '图像理解',
  SEARCH: '联网搜索',
  FETCH: '网页抓取',
  ATTACHMENT_PARSE: '附件解析'
};
async function load(next = 1) {
  loading.value = true;
  const { data, error } = await request<{ content: Charge[]; totalElements: number }>({
    url: '/users/document-charges',
    params: { page: next, size: 10 }
  });
  if (!error && data) {
    rows.value = data.content;
    total.value = data.totalElements;
    page.value = next;
  }
  loading.value = false;
  const result = await request<typeof pending.value>({ url: '/users/document-charges/pending' });
  if (!result.error && result.data) pending.value = result.data;
}
const columns: DataTableColumns<Charge> = [
  { title: '时间', key: 'createdAt', width: 170, render: row => new Date(row.createdAt).toLocaleString('zh-CN') },
  { title: '项目', key: 'operation', width: 100, render: row => operationLabels[row.operation] || row.operation },
  {
    title: '实际用量',
    key: 'usage',
    width: 200,
    render: row => {
      if (['SEARCH', 'FETCH'].includes(row.operation)) return `${row.requests} 次`;
      if (row.operation === 'ATTACHMENT_PARSE' && row.pages === 0) return '免费上传';
      if (['OCR', 'ATTACHMENT_PARSE'].includes(row.operation)) return `${row.pages} 页`;
      return `输入 ${row.inputTokens} / 输出 ${row.outputTokens} Token`;
    }
  },
  { title: 'API 成本（元）', key: 'amountCny', width: 130, render: row => Number(row.amountCny).toFixed(6) },
  {
    title: '扣除 LLM Token',
    key: 'chargedLlmTokens',
    width: 150,
    render: row => row.chargedLlmTokens.toLocaleString()
  },
  {
    title: '每元折算 Token',
    key: 'tokensPerCny',
    width: 150,
    render: row => Number(row.tokensPerCny || 0).toLocaleString()
  },
  { title: '状态', key: 'settled', width: 90, render: row => (row.settled ? '已结算' : '待结算') },
  {
    title: '来源',
    key: 'referenceLabel',
    width: 180,
    ellipsis: { tooltip: true },
    render: row => row.referenceLabel || row.fileMd5 || '—'
  }
];
onMounted(() => load());
</script>

<template>
  <section class="mt-6">
    <div class="mb-3 flex items-center justify-between">
      <h2>工具与解析账单</h2>
      <NButton size="small" @click="load(page)">刷新</NButton>
    </div>
    <p class="mb-3 text-sm text-gray-500">
      搜索、抓取、OCR、图像理解和附件解析分别计费，统一扣除 LLM 余额。免费上传和复用内容不重复收费。
    </p>
    <NAlert v-if="pending.length" type="warning" class="mb-3" title="有调用结果待确认">
      <div v-for="item in pending" :key="item.id">
        {{ new Date(item.createdAt).toLocaleString('zh-CN') }} ·
        {{ operationLabels[item.operation] || item.operation }} ·
        {{ item.state === 'SUCCEEDED' ? '等待结算' : '等待核对结果' }}
      </div>
      确认成功和实际用量后才结算；请勿重复上传待确认的附件。
    </NAlert>
    <NDataTable
      :columns="columns"
      :data="rows"
      :loading="loading"
      :scroll-x="1150"
      :remote="true"
      :pagination="{ page, pageSize: 10, itemCount: total, onChange: load }"
    />
  </section>
</template>
