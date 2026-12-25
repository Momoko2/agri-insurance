<script setup>
import { ref, computed, onMounted } from 'vue'
import { api, post } from './api'

const params = new URLSearchParams(location.search)
const id = params.get('orderId') || '', contractNo = params.get('contractNo') || ''
const detailView = location.pathname === '/m/policy/detail'
const data = ref(null), error = ref(''), busy = ref(false)
const policy = computed(() => data.value?.policy || null)
const source = computed(() => policy.value || data.value || {})
const customer = computed(() => source.value.customer || {})
const subject = computed(() => customer.value.subject || source.value.plan?.subject || {})
const protection = computed(() => customer.value.protection || customer.value.subject || {})
const coverages = computed(() => source.value.plan?.coverages || [])
const done = computed(() => data.value?.status === 'COMPLETED' && !!policy.value)
const dateOnly = value => value ? String(value).slice(0, 10) : '—'
const amount = value => Number(value || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const query = '?contractNo=' + encodeURIComponent(contractNo)
const documentUrl = kind => { const value = policy.value?.documents?.[kind]?.[kind + 'Url']; if (typeof value !== 'string') return ''; try { const u = new URL(value, location.origin); if (u.origin === location.origin && u.pathname === '/api/v1/orders/' + encodeURIComponent(id) + '/documents/' + kind) u.searchParams.set('contractNo', contractNo); return ['http:', 'https:'].includes(u.protocol) && !u.username && !u.password ? u.href : '' } catch { return '' } }
const url = path => path + '?orderId=' + encodeURIComponent(id) + '&contractNo=' + encodeURIComponent(contractNo)
function goBack() { if (detailView) location.assign(url('/m/order/payment-success')); else history.back() }

async function load() {
  if (!/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(id) || !contractNo) { error.value = '订单地址无效，请重新进入投保链接'; return }
  try { data.value = await api('/orders/' + encodeURIComponent(id) + '/completion' + query) } catch (e) { error.value = e.message }
}
async function issue() {
  busy.value = true; error.value = ''
  try { data.value = await post('/orders/' + encodeURIComponent(id) + '/mock-issuance' + query) } catch (e) { error.value = e.message } finally { busy.value = false }
}
onMounted(load)
</script>

<template>
 <main class="result-shell" :class="{ 'has-policy-actions': detailView && done }">
  <header class="result-header"><button aria-label="返回" @click="goBack">‹</button><strong>{{ detailView ? '我的保单' : '投保完成' }}</strong></header>
  <div v-if="error" class="result-error" role="alert">{{ error }}</div>
  <template v-if="data">
   <template v-if="!detailView">
    <section class="result-hero"><div class="result-icon">{{ done ? '✓' : '…' }}</div><h1>{{ done ? '投保成功，已模拟承保' : '核保模拟通过，等待出单' }}</h1><p v-if="done">{{ policy.insurer }}已完成模拟承保<br>模拟电子保单与电子发票已生成</p><p v-else>订单已保存，点击下方按钮模拟保司出单回调</p></section>
    <section class="result-card"><div class="result-row"><span>保单号</span><b>{{ policy?.policyNo || '待生成' }}</b></div><div class="result-row"><span>被保险人</span><b>{{ customer.insuredPersons?.[0]?.name || '—' }}</b></div><div class="result-row"><span>保障期限</span><b>{{ dateOnly(protection.coverageStart) }} 至 {{ dateOnly(protection.coverageEnd) }}</b></div><div class="result-row"><span>保费</span><b>¥{{ amount(source.premium) }}</b></div></section>
    <div class="result-actions"><button v-if="!done && data.mockEnabled" class="result-primary" :disabled="busy" @click="issue">{{ busy ? '处理中…' : '模拟承保回调' }}</button><a v-if="done" class="result-primary" :href="url('/m/policy/detail')">查看电子保单与发票</a></div>
   </template>
   <template v-else-if="done">
    <section class="policy-banner"><h1>{{ source.productName }} · {{ source.planName }}</h1><p>保单号 {{ policy.policyNo }}</p><strong>¥{{ amount(source.premium) }}</strong></section>
    <section class="result-card"><h2>承保信息</h2><div class="result-row"><span>险种</span><b>{{ source.productName }}</b></div><div class="result-row"><span>投保人</span><b>{{ customer.applicant?.name || '—' }}</b></div><div class="result-row"><span>被保险人</span><b>{{ customer.insuredPersons?.[0]?.name || '—' }}</b></div><div class="result-row"><span>共同被保险人</span><b>{{ policy.coinsured }}</b></div><div class="result-row"><span>承保公司</span><b>{{ policy.insurer }}</b></div><div class="result-row"><span>保险期间</span><b>{{ dateOnly(protection.coverageStart) }} 至 {{ dateOnly(protection.coverageEnd) }}</b></div><div class="result-row"><span>保险标的</span><b>{{ [subject.model, subject.deviceName].filter(Boolean).join(' ') || '—' }}</b></div><div class="result-row"><span>设备序列号</span><b>{{ subject.serialNo || '—' }}</b></div><div class="result-row"><span>标的地址</span><b>{{ subject.site || '—' }}</b></div><div class="result-row"><span>融资合同号</span><b>{{ source.contractNo || '—' }}</b></div></section>
    <section class="result-card"><h2>保险金额 / 赔偿限额 <small>人民币</small></h2><div v-for="c in coverages" :key="c.ID" class="result-row"><span>{{ c.NAME }}</span><b>{{ c.LIMIT_AMOUNT || '—' }}</b></div></section>
    <section class="result-card"><h2>免赔说明</h2><div v-for="c in coverages" :key="c.ID" class="result-row"><span>{{ c.NAME }}</span><b>{{ c.DEDUCTIBLE || '—' }}</b></div></section>
    <footer class="policy-action-bar"><section class="policy-action-panel"><div class="policy-action-heading"><h2>保单操作</h2><span>可办理电子保单、发票与批改</span></div><div class="policy-action-buttons"><a :href="documentUrl('policy') || '/api/v1/orders/' + encodeURIComponent(id) + '/documents/policy' + query" target="_blank" rel="noopener noreferrer">电子保单</a><a :href="documentUrl('invoice') || '/api/v1/orders/' + encodeURIComponent(id) + '/documents/invoice' + query" target="_blank" rel="noopener noreferrer">电子发票</a></div></section></footer>
   </template>
   <section v-else class="result-card">保单尚未生成，请先返回模拟承保回调。</section>
  </template>
 </main>
</template>

<style scoped>
.result-shell{min-height:100vh;max-width:640px;margin:auto;background:#f3f4f6;color:#202833;padding-bottom:28px;font-family:Arial,'Microsoft Yahei',sans-serif}.result-header{height:68px;background:#fff;display:flex;align-items:center;justify-content:center;font-size:23px;position:relative}.result-header button{position:absolute;left:22px;border:0;background:transparent;font-size:32px;color:#26364a;cursor:pointer}.result-hero{text-align:center;background:linear-gradient(#e8f7ef,#fff);padding:48px 20px 34px}.result-icon{background:#21b780;color:#fff;border-radius:50%;height:88px;width:88px;display:grid;place-items:center;margin:0 auto 24px;font-size:52px}.result-hero h1{font-size:25px;margin:0 0 16px}.result-hero p,.result-hero small{color:#778ca3;line-height:1.7}.result-card{background:white;border-radius:16px;margin:14px;padding:18px 22px}.result-card h2{font-size:20px;margin:0;padding:2px 0 14px;border-bottom:1px solid #eee}.result-card h2 small{float:right;font-size:13px;color:#9aa6b6;font-weight:normal}.result-row{display:flex;justify-content:space-between;align-items:flex-start;gap:16px;border-bottom:1px solid #eee;padding:14px 0;font-size:16px}.result-row:last-child{border:0}.result-row span{color:#929ba3;flex-shrink:0}.result-row b{text-align:right;font-weight:500;overflow-wrap:anywhere}.result-actions{padding:0 28px}.result-primary{display:block;text-align:center;width:100%;border:0;border-radius:40px;background:linear-gradient(90deg,#ffb900,#ff8b00);color:white;font-size:20px;font-weight:bold;padding:16px;text-decoration:none;cursor:pointer}.result-primary:disabled{opacity:.6}.policy-banner{background:linear-gradient(120deg,#194b91,#337ff0);color:#fff;padding:32px 25px;border-radius:0 0 22px 22px}.policy-banner h1{font-size:24px;margin:0 0 12px}.policy-banner p{margin:0 0 24px}.policy-banner strong{display:block;font-size:34px}.policy-banner small{display:block;margin-top:10px;opacity:.8}.result-hint{font-size:13px;color:#8998a9;line-height:1.5;margin:12px 0}.result-download div{display:flex;gap:12px}.result-download a{flex:1;text-align:center;text-decoration:none;border:1px solid #cfe0f8;background:#f4f8fd;color:#194d91;border-radius:12px;padding:12px;font-weight:bold}.result-error{margin:14px;padding:12px;background:#fff1ef;color:#ad3329;border-radius:8px}
.result-shell.has-policy-actions{padding-bottom:calc(160px + env(safe-area-inset-bottom))}.policy-action-bar{position:fixed;z-index:20;bottom:0;left:50%;transform:translateX(-50%);width:min(100%,640px);padding:12px 16px calc(12px + env(safe-area-inset-bottom));background:rgba(243,244,246,.94);box-sizing:border-box}.policy-action-panel{background:#fff;border:1px solid #dce7f7;border-radius:20px;padding:16px;box-shadow:0 4px 22px rgba(30,55,90,.12)}.policy-action-heading{display:flex;justify-content:space-between;align-items:center;gap:12px;margin-bottom:12px}.policy-action-heading h2{margin:0;color:#194d91;font-size:17px}.policy-action-heading span{color:#98a6b8;font-size:13px}.policy-action-buttons{display:flex;gap:12px}.policy-action-buttons a{flex:1;text-align:center;text-decoration:none;border:1px solid #cfe0f8;background:#f4f8fd;color:#194d91;border-radius:12px;padding:12px;font-weight:bold}
</style>
