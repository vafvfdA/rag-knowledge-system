<script setup lang="ts">
import { computed } from 'vue';
import type { Component } from 'vue';
import { loginModuleRecord } from '@/constants/app';
import { useAppStore } from '@/store/modules/app';
import { useThemeStore } from '@/store/modules/theme';
import { $t } from '@/locales';
import WechatLogin from './modules/wechat-login.vue';
import PwdLogin from './modules/pwd-login.vue';
import CodeLogin from './modules/code-login.vue';
import Register from './modules/register.vue';
import ResetPwd from './modules/reset-pwd.vue';
import BindWechat from './modules/bind-wechat.vue';

interface Props {
  /** The login module */
  module?: UnionKey.LoginModule;
}

const props = defineProps<Props>();

const appStore = useAppStore();
const themeStore = useThemeStore();

interface LoginModule {
  label: string;
  component: Component;
}

const moduleMap: Record<UnionKey.LoginModule, LoginModule> = {
  'wechat-login': { label: loginModuleRecord['wechat-login'], component: WechatLogin },
  'pwd-login': { label: loginModuleRecord['pwd-login'], component: PwdLogin },
  'code-login': { label: loginModuleRecord['code-login'], component: CodeLogin },
  register: { label: loginModuleRecord.register, component: Register },
  'reset-pwd': { label: loginModuleRecord['reset-pwd'], component: ResetPwd },
  'bind-wechat': { label: loginModuleRecord['bind-wechat'], component: BindWechat }
};

const activeModule = computed(() => moduleMap[props.module || 'wechat-login']);
const isRegisterModule = computed(() => (props.module || 'wechat-login') === 'register');

const isWechatModule = computed(() => (props.module || 'wechat-login') === 'wechat-login');
</script>

<template>
  <div class="login-page" :class="{ 'login-page--dark': themeStore.darkMode }">
    <header class="login-header">
      <div class="login-brand">
        <SystemLogo class="brand-symbol" />
        <span>{{ $t('system.title') }}</span>
        <span class="brand-divider"></span>
        <span class="brand-description">AI 知识库</span>
      </div>
      <div class="login-preferences">
        <ThemeSchemaSwitch
          :theme-schema="themeStore.themeScheme"
          :show-tooltip="false"
          class="text-18px"
          @switch="themeStore.toggleThemeScheme"
        />
        <LangSwitch
          v-if="themeStore.header.multilingual.visible"
          :lang="appStore.locale"
          :lang-options="appStore.localeOptions"
          :show-tooltip="false"
          @change-lang="appStore.changeLocale"
        />
      </div>
    </header>
    <main class="login-shell" :class="{ 'login-shell--register': isRegisterModule }">
      <section v-if="!isRegisterModule" class="login-story" aria-label="派聪明知识库">
        <div class="story-eyebrow">
          <span></span>
          与你的知识，重新连接
        </div>
        <h2>
          你的知识，
          <br />
          随问随答。
        </h2>
        <p class="story-description">
          从散落的文档，到有据可查的答案。
          <br />
          让 AI 帮你读懂、找到、用好每一份知识。
        </p>
        <div class="knowledge-preview" aria-hidden="true">
          <div class="source-documents">
            <div class="source-document document-pdf">
              <span class="document-type">PDF</span>
              <span class="document-line"></span>
              <span class="document-line short"></span>
              <span class="document-caption">研究报告</span>
            </div>
            <div class="source-document document-doc">
              <span class="document-type">DOC</span>
              <span class="document-line"></span>
              <span class="document-line short"></span>
              <span class="document-caption">项目文档</span>
            </div>
            <div class="source-document document-md">
              <span class="document-type">MD</span>
              <span class="document-line"></span>
              <span class="document-line short"></span>
              <span class="document-caption">学习笔记</span>
            </div>
          </div>
          <div class="knowledge-connector"><span></span></div>
          <div class="answer-preview">
            <div class="answer-heading">
              <SystemLogo />
              <span>每个答案，都有出处</span>
              <span class="answer-spark">✦</span>
            </div>
            <div class="answer-line"></div>
            <div class="answer-line medium"></div>
            <div class="answer-source">
              <span class="source-number">1</span>
              来自你的知识库
              <span class="source-check">✓</span>
            </div>
          </div>
        </div>
        <div class="story-footer">
          <span>文档解析</span>
          <i></i>
          <span>智能问答</span>
          <i></i>
          <span>来源可溯</span>
        </div>
      </section>
      <section class="login-form-panel">
        <div class="login-content" :class="{ 'login-content--register': isRegisterModule }">
          <div class="login-heading">
            <span class="login-welcome">欢迎使用派聪明</span>
            <h1>{{ $t(activeModule.label) }}</h1>
            <p v-if="isWechatModule">打开微信扫一扫，即可开始</p>
            <p v-else-if="!isRegisterModule">欢迎回来，继续你的知识探索</p>
          </div>
          <Transition :name="themeStore.page.animateMode" mode="out-in">
            <component :is="activeModule.component" />
          </Transition>
        </div>
      </section>
    </main>
    <footer class="login-footer">派聪明 · 让知识触手可及</footer>
  </div>
</template>

<style scoped>
.login-page {
  --login-text: #242536;
  --login-muted: #707286;
  --login-border: #e9e9f0;
  --login-surface: #fff;
  --login-accent: #6b61df;
  min-height: 100svh;
  height: 100%;
  overflow-y: auto;
  padding: 28px 40px 20px;
  display: flex;
  flex-direction: column;
  color: var(--login-text);
  background: #f7f8fb;
}
.login-header {
  width: min(1040px, 100%);
  margin: 0 auto 32px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-shrink: 0;
}
.login-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 20px;
  font-weight: 650;
}
.brand-symbol {
  color: var(--login-accent);
  font-size: 34px;
}
.brand-divider {
  width: 1px;
  height: 16px;
  margin: 0 4px;
  background: #dcdde8;
}
.brand-description {
  color: var(--login-muted);
  font-size: 13px;
  font-weight: 400;
  letter-spacing: 1px;
}
.login-preferences {
  display: flex;
  align-items: center;
  gap: 12px;
  color: var(--login-muted);
}
.login-shell {
  display: grid;
  grid-template-columns: 1fr 1fr;
  width: min(1040px, 100%);
  min-height: 610px;
  margin: auto;
  flex-shrink: 0;
  overflow: hidden;
  border: 1px solid var(--login-border);
  border-radius: 24px;
  background: var(--login-surface);
  box-shadow: 0 12px 60px -24px #28224b20;
}
.login-story {
  position: relative;
  display: flex;
  flex-direction: column;
  padding: 48px 48px 32px;
  background: #efedf9;
}
.story-eyebrow {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #756f9c;
  letter-spacing: 2px;
}
.story-eyebrow > span {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #8b80d6;
}
.login-story h2 {
  margin: 24px 0 16px;
  font-size: 44px;
  font-weight: 650;
  line-height: 1.3;
  letter-spacing: -1.5px;
  color: #34304e;
}
.story-description {
  font-size: 14px;
  line-height: 1.9;
  color: #746d87;
}
.knowledge-preview {
  width: 100%;
  max-width: 340px;
  margin: 36px auto 24px;
}
.source-documents {
  display: flex;
  justify-content: center;
  gap: 14px;
  padding: 0 12px;
}
.source-document {
  width: 88px;
  height: 103px;
  padding: 12px;
  border: 1px solid #fff;
  border-radius: 10px;
  background: #ffffffb8;
  box-shadow: 0 4px 12px #65578907;
}
.document-pdf {
  transform: translateY(6px) rotate(-8deg);
}
.document-md {
  transform: translateY(6px) rotate(8deg);
}
.document-type {
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 1px;
  color: #b67f72;
}
.document-doc .document-type {
  color: #7c8eb9;
}
.document-md .document-type {
  color: #8e80b6;
}
.document-line {
  display: block;
  height: 3px;
  background: #e5e2ed;
  margin-top: 9px;
  border-radius: 2px;
}
.document-line.short {
  margin-top: 6px;
  width: 65%;
}
.document-caption {
  display: block;
  margin-top: 9px;
  font-size: 9px;
  color: #918a9f;
}
.knowledge-connector {
  display: flex;
  justify-content: center;
  height: 28px;
}
.knowledge-connector > span {
  border-left: 1px dashed #c6bde3;
}
.answer-preview {
  padding: 19px 22px 15px;
  background: #fff;
  border: 1px solid #e5e0f2;
  border-radius: 14px;
  box-shadow: 0 12px 24px -12px #6e5a9e25;
  transform: rotate(-2deg);
}
.answer-heading {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 17px;
  font-size: 13px;
  font-weight: 550;
  color: #53476f;
}
.answer-heading > svg {
  color: #7d6ac6;
  font-size: 22px;
}
.answer-spark {
  margin-left: auto;
  color: #b5a7dc;
}
.answer-line {
  width: 95%;
  height: 5px;
  background: #eeecf4;
  margin-top: 9px;
  border-radius: 3px;
}
.answer-line.medium {
  width: 72%;
}
.answer-source {
  display: flex;
  align-items: center;
  gap: 7px;
  margin-top: 17px;
  padding-top: 12px;
  border-top: 1px solid #f1eff6;
  font-size: 10px;
  color: #938aa5;
}
.source-number {
  display: grid;
  place-items: center;
  width: 16px;
  height: 16px;
  border-radius: 4px;
  color: #8c79b5;
  background: #f0ecf8;
  font-size: 9px;
}
.source-check {
  margin-left: auto;
  color: #8faaa0;
}
.story-footer {
  margin-top: auto;
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 16px;
  color: #746c82;
  font-size: 11px;
  letter-spacing: 1px;
}
.story-footer i {
  width: 3px;
  height: 3px;
  background: #c2bad4;
  border-radius: 50%;
}
.login-form-panel {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 44px 48px;
}
.login-content {
  width: 100%;
  max-width: 340px;
}
.login-heading {
  text-align: center;
  margin-bottom: 28px;
}
.login-welcome {
  display: block;
  font-size: 12px;
  letter-spacing: 1px;
  color: var(--login-muted);
  margin-bottom: 10px;
}
.login-heading h1 {
  font-size: 26px;
  line-height: 1.5;
  font-weight: 650;
  letter-spacing: 0.5px;
  color: var(--login-text);
}
.login-heading p {
  font-size: 13px;
  color: var(--login-muted);
  margin-top: 6px;
}
.login-footer {
  flex-shrink: 0;
  text-align: center;
  font-size: 11px;
  letter-spacing: 1px;
  color: #777683;
  padding-top: 28px;
}
.login-shell--register {
  grid-template-columns: 1fr;
  min-height: auto;
}
.login-content--register {
  max-width: 860px;
}
.login-page--dark {
  --login-text: #e7e5f2;
  --login-muted: #9995ad;
  --login-border: #353340;
  --login-surface: #24232d;
  --login-accent: #a59bea;
  background: #191820;
}
.login-page--dark .login-story {
  background: #2e293e;
}
.login-page--dark .login-story h2 {
  color: #e2dcef;
}
.login-page--dark .story-description,
.login-page--dark .story-eyebrow {
  color: #ada1c3;
}
.login-page--dark .source-document {
  background: #40394e;
  border-color: #50465f;
}
.login-page--dark .document-line {
  background: #5c526a;
}
.login-page--dark .answer-preview {
  background: #3b334b;
  border-color: #50465f;
}
.login-page--dark .answer-heading {
  color: #d5c8ea;
}
.login-page--dark .answer-line {
  background: #51465f;
}
.login-page--dark .answer-source {
  border-color: #51465f;
  color: #b4a6c8;
}
.login-page--dark .source-number {
  background: #51465f;
  color: #c5b6df;
}
@media (max-width: 1000px) {
  .login-story {
    padding: 40px 32px 30px;
  }
  .login-story h2 {
    font-size: 38px;
  }
  .login-form-panel {
    padding: 40px 32px;
  }
}
@media (max-width: 760px) {
  .login-page {
    padding: 24px 20px 20px;
  }
  .login-header {
    margin-bottom: 28px;
  }
  .login-story {
    display: none;
  }
  .login-shell {
    grid-template-columns: 1fr;
    max-width: 440px;
    min-height: 570px;
    border-radius: 20px;
  }
  .login-form-panel {
    padding: 36px 28px;
  }
  .login-brand {
    font-size: 18px;
  }
  .brand-symbol {
    font-size: 30px;
  }
  .brand-description {
    font-size: 11px;
  }
  .login-shell--register {
    min-height: auto;
  }
}
@media (max-width: 380px) {
  .login-page {
    padding: 20px 12px 16px;
  }
  .login-form-panel {
    padding: 32px 20px;
  }
  .brand-divider,
  .brand-description {
    display: none;
  }
}
</style>
