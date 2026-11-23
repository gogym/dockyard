<template>
  <div class="about-page">
    <!-- 品牌横幅：品牌蓝渐变 + 白底 logo 卡 -->
    <div class="hero">
      <div class="hero-logo">
        <img :src="logoSrc" alt="DockYard" />
      </div>
      <div class="hero-text">
        <div class="hero-name">
          {{ appName }}
          <a-tag color="arcoblue" size="small">v{{ pkg.version }}</a-tag>
        </div>
        <div class="hero-tagline">{{ t('about.hero.tagline') }}</div>
      </div>
    </div>

    <!-- 平台简介 -->
    <a-card :bordered="false" class="section-card">
      <template #title>
        <icon-info-circle class="section-icon" />
        {{ t('about.intro.title') }}
      </template>
      <p class="intro-body">{{ t('about.intro.body') }}</p>
    </a-card>

    <!-- 功能矩阵 -->
    <a-card :bordered="false" class="section-card">
      <template #title>
        <icon-apps class="section-icon" />
        {{ t('about.features.title') }}
      </template>
      <div class="feature-grid">
        <div v-for="f in features" :key="f.icon" class="feature-card">
          <div class="feature-icon" :style="{ color: f.color }">
            <component :is="f.icon" />
          </div>
          <div class="feature-text">
            <div class="feature-title">{{ t(f.titleKey) }}</div>
            <div class="feature-desc">{{ t(f.descKey) }}</div>
          </div>
        </div>
      </div>
    </a-card>

    <!-- 价值体系：关键数字 + 四大价值支柱 -->
    <a-card :bordered="false" class="section-card">
      <template #title>
        <icon-highlight class="section-icon" />
        {{ t('about.value.title') }}
      </template>
      <p class="section-subtitle">{{ t('about.value.subtitle') }}</p>
      <div class="value-stats">
        <div
          v-for="(s, i) in valueStats"
          :key="s.labelKey"
          class="value-stat"
          :class="`hue-${s.hue}`"
          :style="{ animationDelay: `${i * 70}ms` }"
        >
          <div class="value-stat-num">{{ s.value }}</div>
          <div class="value-stat-label">{{ t(s.labelKey) }}</div>
        </div>
      </div>
      <div class="pillar-grid">
        <div
          v-for="(p, i) in pillars"
          :key="p.titleKey"
          class="pillar-card"
          :class="`hue-${p.hue}`"
          :style="{ animationDelay: `${120 + i * 90}ms` }"
        >
          <div class="pillar-head">
            <div class="pillar-icon">
              <component :is="p.icon" />
            </div>
            <div>
              <div class="pillar-title">{{ t(p.titleKey) }}</div>
              <div class="pillar-slogan">{{ t(p.sloganKey) }}</div>
            </div>
          </div>
          <ul class="pillar-points">
            <li v-for="b in p.bullets" :key="b">
              <icon-check-circle-fill class="point-icon" />
              <span>{{ t(b) }}</span>
            </li>
          </ul>
        </div>
      </div>
    </a-card>

    <!-- 与 Jenkins 对比：发布路径 + 逐维度对照 -->
    <a-card :bordered="false" class="section-card">
      <template #title>
        <icon-swap class="section-icon" />
        {{ t('about.compare.title') }}
      </template>
      <p class="section-subtitle">{{ t('about.compare.subtitle') }}</p>

      <div class="path-lanes">
        <div class="path-lane lane-jenkins">
          <span class="lane-tag">{{ t('about.compare.col.jenkins') }}</span>
          <template v-for="(step, i) in jenkinsPath" :key="step">
            <span class="path-chip">{{ t(step) }}</span>
            <icon-arrow-right
              v-if="i < jenkinsPath.length - 1"
              class="path-arrow"
            />
          </template>
        </div>
        <div class="path-lane lane-dockyard">
          <span class="lane-tag">{{ t('about.compare.col.dockyard') }}</span>
          <template v-for="(step, i) in dockyardPath" :key="step">
            <span class="path-chip">{{ t(step) }}</span>
            <icon-arrow-right
              v-if="i < dockyardPath.length - 1"
              class="path-arrow"
            />
          </template>
        </div>
      </div>

      <div class="compare-table">
        <div class="compare-row compare-head">
          <div class="compare-dim">{{ t('about.compare.col.dim') }}</div>
          <div class="compare-jenkins">{{ t('about.compare.col.jenkins') }}</div>
          <div class="compare-dockyard">
            {{ t('about.compare.col.dockyard') }}
            <span class="dockyard-badge">{{ t('about.compare.col.badge') }}</span>
          </div>
        </div>
        <div v-for="row in compareRows" :key="row.dimKey" class="compare-row">
          <div class="compare-dim">
            <component :is="row.icon" class="dim-icon" />
            <span>{{ t(row.dimKey) }}</span>
          </div>
          <div class="compare-jenkins">
            <span class="cell-label">{{ t('about.compare.col.jenkins') }}</span>
            <icon-minus-circle-fill class="cell-icon icon-lack" />
            <span>{{ t(row.jenkinsKey) }}</span>
          </div>
          <div class="compare-dockyard">
            <span class="cell-label">{{ t('about.compare.col.dockyard') }}</span>
            <icon-check-circle-fill class="cell-icon icon-win" />
            <span>{{ t(row.dockyardKey) }}</span>
          </div>
        </div>
      </div>
      <div class="compare-note">
        <icon-info-circle class="note-icon" />
        <span>{{ t('about.compare.note') }}</span>
      </div>
    </a-card>

    <!-- 架构总览 -->
    <a-card :bordered="false" class="section-card">
      <template #title>
        <icon-cloud class="section-icon" />
        {{ t('about.arch.title') }}
      </template>
      <p class="arch-desc">{{ t('about.arch.desc') }}</p>
      <div class="arch-stack">
        <template v-for="(layer, i) in archLayers" :key="layer.labelKey">
          <div class="arch-layer">
            <div class="arch-label">{{ t(layer.labelKey) }}</div>
            <div class="arch-items">{{ t(layer.itemsKey) }}</div>
          </div>
          <icon-arrow-down v-if="i < archLayers.length - 1" class="arch-arrow" />
        </template>
      </div>
    </a-card>

    <!-- 技术栈 -->
    <a-card :bordered="false" class="section-card">
      <template #title>
        <icon-code class="section-icon" />
        {{ t('about.stack.title') }}
      </template>
      <div class="stack-tags">
        <span v-for="s in stack" :key="s" class="stack-tag">{{ s }}</span>
      </div>
    </a-card>

    <!-- 运行信息 -->
    <a-card :bordered="false" class="section-card">
      <template #title>
        <icon-desktop class="section-icon" />
        {{ t('about.meta.title') }}
      </template>
      <a-descriptions :column="{ xs: 1, md: 3 }" size="medium">
        <a-descriptions-item :label="t('about.meta.version')">v{{ pkg.version }}</a-descriptions-item>
        <a-descriptions-item :label="t('about.meta.license')">
          {{ t('about.meta.licenseValue') }}
        </a-descriptions-item>
        <a-descriptions-item :label="t('about.meta.author')">gogym</a-descriptions-item>
      </a-descriptions>
      <div class="license-note">{{ t('about.meta.licenseNote') }}</div>
      <div class="copyright">Copyright © 2026 gogym · {{ pkg.description }}</div>
    </a-card>
  </div>
</template>

<script setup lang="ts">
  /**
   * 关于页：品牌化展示平台简介、功能矩阵、核心优势、架构总览、
   * 技术栈与运行信息（版本/License/作者），纯静态无接口依赖。
   */
  import { useI18n } from 'vue-i18n';
  import logoSrc from '@/assets/logo.svg?url';
  import pkg from '../../../package.json';

  const { t } = useI18n();
  const appName = 'DockYard';

  // 功能矩阵（图标色随 Arco 调色板，扁平风格）
  const features = [
    { icon: 'icon-cloud', color: 'rgb(var(--arcoblue-6))', titleKey: 'about.feature.deploy.title', descKey: 'about.feature.deploy.desc' },
    { icon: 'icon-safe', color: 'rgb(var(--orange-6))', titleKey: 'about.feature.approval.title', descKey: 'about.feature.approval.desc' },
    { icon: 'icon-computer', color: 'rgb(var(--cyan-6))', titleKey: 'about.feature.status.title', descKey: 'about.feature.status.desc' },
    { icon: 'icon-storage', color: 'rgb(var(--purple-6))', titleKey: 'about.feature.server.title', descKey: 'about.feature.server.desc' },
    { icon: 'icon-lock', color: 'rgb(var(--red-6))', titleKey: 'about.feature.credential.title', descKey: 'about.feature.credential.desc' },
    { icon: 'icon-schedule', color: 'rgb(var(--green-6))', titleKey: 'about.feature.trigger.title', descKey: 'about.feature.trigger.desc' },
    { icon: 'icon-bar-chart', color: 'rgb(var(--blue-6))', titleKey: 'about.feature.report.title', descKey: 'about.feature.report.desc' },
    { icon: 'icon-history', color: 'rgb(var(--gray-6))', titleKey: 'about.feature.audit.title', descKey: 'about.feature.audit.desc' },
  ];

  // 价值体系：关键数字（hue 复用 Arco 调色板）
  const valueStats = [
    { value: '0', hue: 'blue', labelKey: 'about.value.stat.script' },
    { value: '0', hue: 'green', labelKey: 'about.value.stat.plugin' },
    { value: '3', hue: 'orange', labelKey: 'about.value.stat.step' },
    { value: '4', hue: 'purple', labelKey: 'about.value.stat.dora' },
  ];

  // 四大价值支柱：简单 / 便捷 / 可控 / 可度量
  const pillars = [
    {
      icon: 'icon-bulb',
      hue: 'blue',
      titleKey: 'about.value.pillar.simple.title',
      sloganKey: 'about.value.pillar.simple.slogan',
      bullets: [
        'about.value.pillar.simple.b1',
        'about.value.pillar.simple.b2',
        'about.value.pillar.simple.b3',
      ],
    },
    {
      icon: 'icon-thunderbolt',
      hue: 'green',
      titleKey: 'about.value.pillar.convenient.title',
      sloganKey: 'about.value.pillar.convenient.slogan',
      bullets: [
        'about.value.pillar.convenient.b1',
        'about.value.pillar.convenient.b2',
        'about.value.pillar.convenient.b3',
      ],
    },
    {
      icon: 'icon-safe',
      hue: 'orange',
      titleKey: 'about.value.pillar.control.title',
      sloganKey: 'about.value.pillar.control.slogan',
      bullets: [
        'about.value.pillar.control.b1',
        'about.value.pillar.control.b2',
        'about.value.pillar.control.b3',
      ],
    },
    {
      icon: 'icon-bar-chart',
      hue: 'purple',
      titleKey: 'about.value.pillar.measure.title',
      sloganKey: 'about.value.pillar.measure.slogan',
      bullets: [
        'about.value.pillar.measure.b1',
        'about.value.pillar.measure.b2',
        'about.value.pillar.measure.b3',
      ],
    },
  ];

  // 发布路径对比：Jenkins 典型自建路径 vs DockYard 三步
  const jenkinsPath = [
    'about.compare.path.j1',
    'about.compare.path.j2',
    'about.compare.path.j3',
    'about.compare.path.j4',
  ];
  const dockyardPath = [
    'about.compare.path.d1',
    'about.compare.path.d2',
    'about.compare.path.d3',
  ];

  // 逐维度对照（基于典型自建 Jenkins 实践，非集成关系）
  const compareRows = [
    { icon: 'icon-compass', dimKey: 'about.compare.row.threshold.dim', jenkinsKey: 'about.compare.row.threshold.jenkins', dockyardKey: 'about.compare.row.threshold.dockyard' },
    { icon: 'icon-tool', dimKey: 'about.compare.row.plugins.dim', jenkinsKey: 'about.compare.row.plugins.jenkins', dockyardKey: 'about.compare.row.plugins.dockyard' },
    { icon: 'icon-code', dimKey: 'about.compare.row.pipeline.dim', jenkinsKey: 'about.compare.row.pipeline.jenkins', dockyardKey: 'about.compare.row.pipeline.dockyard' },
    { icon: 'icon-user-group', dimKey: 'about.compare.row.approval.dim', jenkinsKey: 'about.compare.row.approval.jenkins', dockyardKey: 'about.compare.row.approval.dockyard' },
    { icon: 'icon-eye', dimKey: 'about.compare.row.observe.dim', jenkinsKey: 'about.compare.row.observe.jenkins', dockyardKey: 'about.compare.row.observe.dockyard' },
    { icon: 'icon-swap', dimKey: 'about.compare.row.rollback.dim', jenkinsKey: 'about.compare.row.rollback.jenkins', dockyardKey: 'about.compare.row.rollback.dockyard' },
    { icon: 'icon-layers', dimKey: 'about.compare.row.env.dim', jenkinsKey: 'about.compare.row.env.jenkins', dockyardKey: 'about.compare.row.env.dockyard' },
    { icon: 'icon-lock', dimKey: 'about.compare.row.credential.dim', jenkinsKey: 'about.compare.row.credential.jenkins', dockyardKey: 'about.compare.row.credential.dockyard' },
    { icon: 'icon-trophy', dimKey: 'about.compare.row.metrics.dim', jenkinsKey: 'about.compare.row.metrics.jenkins', dockyardKey: 'about.compare.row.metrics.dockyard' },
    { icon: 'icon-desktop', dimKey: 'about.compare.row.ux.dim', jenkinsKey: 'about.compare.row.ux.jenkins', dockyardKey: 'about.compare.row.ux.dockyard' },
  ];

  // 架构三层（自上而下）
  const archLayers = [
    { labelKey: 'about.arch.frontend.label', itemsKey: 'about.arch.frontend.items' },
    { labelKey: 'about.arch.backend.label', itemsKey: 'about.arch.backend.items' },
    { labelKey: 'about.arch.engine.label', itemsKey: 'about.arch.engine.items' },
  ];

  const stack = [
    'Vue 3',
    'TypeScript',
    'Vite',
    'Arco Design Vue',
    'Pinia',
    'vue-i18n',
    'ECharts',
    'Spring Boot',
    'MyBatis-Plus',
    'MySQL',
    'Docker',
    'Docker Compose',
    'JSch',
    'SSE',
  ];
</script>

<style scoped lang="less">
  // 与其他页面一致：不限宽、不额外加内边距，两侧边距由 layout-content 统一提供
  .hero {
    display: flex;
    gap: 20px;
    align-items: center;
    margin-bottom: 16px;
    padding: 28px 32px;
    background: linear-gradient(105deg, rgb(var(--arcoblue-6)) 0%, rgb(var(--arcoblue-8)) 100%);
    border-radius: 8px;

    .hero-logo {
      display: flex;
      align-items: center;
      justify-content: center;
      width: 72px;
      height: 72px;
      background-color: #fff;
      border-radius: 16px;
      box-shadow: 0 4px 12px rgb(0 0 0 / 15%);

      img {
        width: 52px;
        height: 52px;
      }
    }

    .hero-text {
      color: #fff;

      .hero-name {
        display: flex;
        gap: 8px;
        align-items: center;
        font-weight: 600;
        font-size: 24px;
      }

      .hero-tagline {
        margin-top: 6px;
        font-size: 14px;
        opacity: 0.9;
      }
    }
  }

  .section-card {
    margin-bottom: 16px;

    .section-icon {
      margin-right: 6px;
      color: rgb(var(--arcoblue-6));
      vertical-align: -2px;
    }
  }

  .intro-body {
    margin: 0;
    color: var(--color-text-1);
    line-height: 1.9;
  }

  .section-subtitle {
    margin: 0 0 16px;
    color: var(--color-text-3);
    font-size: 13px;
  }

  // 价值支柱色相：统一借用 Arco 调色板，通过 CSS 变量下发
  .hue-blue {
    --hue: var(--arcoblue-6);
    --hue-bg: var(--arcoblue-1);
    --hue-border: var(--arcoblue-3);
  }

  .hue-green {
    --hue: var(--green-6);
    --hue-bg: var(--green-1);
    --hue-border: var(--green-3);
  }

  .hue-orange {
    --hue: var(--orange-6);
    --hue-bg: var(--orange-1);
    --hue-border: var(--orange-3);
  }

  .hue-purple {
    --hue: var(--purple-6);
    --hue-bg: var(--purple-1);
    --hue-border: var(--purple-3);
  }

  .feature-grid {
    display: grid;
    grid-template-columns: repeat(4, 1fr);
    gap: 12px;
  }

  .feature-card {
    display: flex;
    gap: 12px;
    align-items: flex-start;
    padding: 14px;
    border: 1px solid var(--color-border-2);
    border-radius: 8px;
    transition: box-shadow 0.2s, border-color 0.2s;

    &:hover {
      border-color: rgb(var(--arcoblue-6));
      box-shadow: 0 4px 12px rgb(0 0 0 / 8%);
    }

    .feature-icon {
      font-size: 22px;
      line-height: 1;
    }

    .feature-title {
      color: var(--color-text-1);
      font-weight: 500;
    }

    .feature-desc {
      margin-top: 4px;
      color: var(--color-text-3);
      font-size: 12px;
      line-height: 1.6;
    }
  }

  // ========== 价值体系 ==========
  .value-stats {
    display: grid;
    grid-template-columns: repeat(4, 1fr);
    margin-bottom: 16px;
    padding: 6px 0;
    background-color: var(--color-fill-1);
    border-radius: 8px;
  }

  .value-stat {
    padding: 12px 8px;
    text-align: center;
    animation: rise 0.5s cubic-bezier(0.22, 1, 0.36, 1) both;

    & + & {
      border-left: 1px solid var(--color-border-2);
    }

    .value-stat-num {
      color: rgb(var(--hue));
      font-weight: 700;
      font-size: 30px;
      line-height: 1.2;
    }

    .value-stat-label {
      margin-top: 2px;
      color: var(--color-text-3);
      font-size: 12px;
    }
  }

  .pillar-grid {
    display: grid;
    grid-template-columns: repeat(4, 1fr);
    gap: 12px;
  }

  .pillar-card {
    position: relative;
    padding: 16px;
    overflow: hidden;
    background-color: var(--color-bg-2);
    border: 1px solid var(--color-border-2);
    border-radius: 10px;
    transition: transform 0.2s, border-color 0.2s, box-shadow 0.2s;
    animation: rise 0.5s cubic-bezier(0.22, 1, 0.36, 1) both;

    // 顶部色相渐变条，标识支柱归属
    &::before {
      position: absolute;
      top: 0;
      right: 0;
      left: 0;
      height: 3px;
      background: linear-gradient(90deg, rgb(var(--hue)), transparent);
      content: '';
    }

    &:hover {
      border-color: rgb(var(--hue-border));
      box-shadow: 0 8px 20px rgb(0 0 0 / 10%);
      transform: translateY(-3px);
    }

    .pillar-head {
      display: flex;
      gap: 10px;
      align-items: center;
      margin-bottom: 12px;
    }

    .pillar-icon {
      display: flex;
      flex-shrink: 0;
      align-items: center;
      justify-content: center;
      width: 38px;
      height: 38px;
      color: rgb(var(--hue));
      font-size: 20px;
      background-color: rgb(var(--hue-bg));
      border-radius: 10px;
    }

    .pillar-title {
      color: var(--color-text-1);
      font-weight: 600;
      font-size: 15px;
    }

    .pillar-slogan {
      margin-top: 2px;
      color: rgb(var(--hue));
      font-size: 12px;
    }

    .pillar-points {
      margin: 0;
      padding: 0;
      list-style: none;

      li {
        display: flex;
        gap: 8px;
        align-items: flex-start;
        color: var(--color-text-2);
        font-size: 13px;
        line-height: 1.65;

        & + li {
          margin-top: 8px;
        }
      }

      .point-icon {
        flex-shrink: 0;
        margin-top: 4px;
        color: rgb(var(--hue));
        font-size: 14px;
      }
    }
  }

  // ========== 与 Jenkins 对比 ==========
  .path-lanes {
    display: flex;
    flex-direction: column;
    gap: 10px;
    margin-bottom: 16px;
  }

  .path-lane {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    align-items: center;
    padding: 10px 14px;
    border-radius: 8px;

    .lane-tag {
      padding: 2px 10px;
      font-weight: 600;
      font-size: 12px;
      border-radius: 999px;
    }

    .path-chip {
      padding: 4px 10px;
      font-size: 12px;
      border-radius: 999px;
    }

    .path-arrow {
      color: var(--color-text-4);
      font-size: 12px;
    }
  }

  .lane-jenkins {
    background-color: var(--color-fill-1);
    border: 1px dashed var(--color-border-3);

    .lane-tag {
      color: var(--color-text-2);
      background-color: var(--color-fill-3);
    }

    .path-chip {
      color: var(--color-text-3);
      background-color: var(--color-bg-2);
      border: 1px solid var(--color-border-2);
    }
  }

  .lane-dockyard {
    background-color: rgb(var(--arcoblue-1));
    border: 1px solid rgb(var(--arcoblue-3));

    .lane-tag {
      color: #fff;
      background-color: rgb(var(--arcoblue-6));
    }

    .path-chip {
      color: rgb(var(--arcoblue-7));
      font-weight: 500;
      background-color: var(--color-bg-2);
      border: 1px solid rgb(var(--arcoblue-3));
    }
  }

  .compare-table {
    overflow: hidden;
    border: 1px solid var(--color-border-2);
    border-radius: 10px;
  }

  .compare-row {
    display: grid;
    grid-template-columns: 150px 1fr 1.15fr;

    &:not(:last-child) {
      border-bottom: 1px solid var(--color-border-2);
    }
  }

  .compare-dim,
  .compare-jenkins,
  .compare-dockyard {
    display: flex;
    gap: 8px;
    align-items: flex-start;
    padding: 12px 14px;
    font-size: 13px;
    line-height: 1.6;
    transition: background-color 0.2s;
  }

  .compare-dim {
    align-items: center;
    color: var(--color-text-1);
    font-weight: 500;

    .dim-icon {
      flex-shrink: 0;
      color: rgb(var(--arcoblue-6));
      font-size: 15px;
    }
  }

  .compare-jenkins {
    color: var(--color-text-3);

    .icon-lack {
      flex-shrink: 0;
      margin-top: 4px;
      color: var(--color-text-4);
    }
  }

  .compare-dockyard {
    color: var(--color-text-1);
    background-color: rgb(var(--arcoblue-1));
    border-left: 1px solid rgb(var(--arcoblue-2));

    .icon-win {
      flex-shrink: 0;
      margin-top: 4px;
      color: rgb(var(--green-6));
    }
  }

  .compare-head {
    font-weight: 600;
    background-color: var(--color-fill-1);

    .compare-dim,
    .compare-jenkins {
      align-items: center;
      color: var(--color-text-2);
    }

    .compare-dockyard {
      align-items: center;
      color: #fff;
      background: linear-gradient(
        105deg,
        rgb(var(--arcoblue-6)),
        rgb(var(--arcoblue-8))
      );
    }
  }

  .dockyard-badge {
    margin-left: 8px;
    padding: 1px 8px;
    font-weight: 400;
    font-size: 11px;
    background-color: rgb(255 255 255 / 20%);
    border: 1px solid rgb(255 255 255 / 45%);
    border-radius: 999px;
  }

  // 窄屏下折行展示的列名标签，桌面隐藏
  .cell-label {
    display: none;
  }

  // 行 hover 高亮：置于基础样式之后，避免选择器特异性降序
  .compare-row:not(.compare-head):hover {
    .compare-dim,
    .compare-jenkins {
      background-color: var(--color-fill-1);
    }

    .compare-dockyard {
      background-color: rgb(var(--arcoblue-2));
    }
  }

  .compare-note {
    display: flex;
    gap: 8px;
    align-items: flex-start;
    margin-top: 14px;
    padding: 10px 14px;
    color: var(--color-text-3);
    font-size: 12px;
    line-height: 1.7;
    background-color: var(--color-fill-1);
    border-radius: 8px;

    .note-icon {
      flex-shrink: 0;
      margin-top: 3px;
      color: rgb(var(--arcoblue-6));
    }
  }

  @keyframes rise {
    from {
      transform: translateY(14px);
      opacity: 0;
    }

    to {
      transform: none;
      opacity: 1;
    }
  }

  .arch-desc {
    margin: 0 0 16px;
    color: var(--color-text-2);
  }

  .arch-stack {
    display: flex;
    flex-direction: column;
    align-items: stretch;

    .arch-layer {
      display: flex;
      gap: 16px;
      align-items: center;
      padding: 14px 18px;
      background-color: var(--color-fill-1);
      border-radius: 8px;

      .arch-label {
        flex-shrink: 0;
        width: 88px;
        color: rgb(var(--arcoblue-6));
        font-weight: 500;
        text-align: center;
      }

      .arch-items {
        color: var(--color-text-1);
        word-break: break-all;
      }
    }

    .arch-arrow {
      margin: 4px 0;
      color: var(--color-text-4);
    }
  }

  .stack-tags {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;

    .stack-tag {
      padding: 4px 12px;
      color: rgb(var(--arcoblue-6));
      font-size: 12px;
      background-color: rgb(var(--arcoblue-1));
      border-radius: 4px;
    }
  }

  .license-note {
    margin-top: 16px;
    padding: 8px 12px;
    color: rgb(var(--orange-8));
    font-size: 12px;
    line-height: 1.7;
    background-color: rgb(var(--orange-1));
    border-radius: 4px;
  }

  .copyright {
    margin-top: 12px;
    color: var(--color-text-4);
    font-size: 12px;
  }

  // ========== 窄屏适配 ==========
  @media (max-width: 1100px) {
    .feature-grid,
    .pillar-grid {
      grid-template-columns: repeat(2, 1fr);
    }
  }

  @media (max-width: 560px) {
    .feature-grid,
    .pillar-grid {
      grid-template-columns: 1fr;
    }
  }

  @media (max-width: 768px) {
    .value-stats {
      grid-template-columns: repeat(2, 1fr);
    }

    .value-stat + .value-stat {
      border-left: 0;
    }

    // 对比表折行为卡片：维度作标题，两列上下堆叠并显示列名
    .compare-head {
      display: none;
    }

    .compare-row {
      grid-template-columns: 1fr;
    }

    .compare-dim {
      padding: 10px 14px;
      font-weight: 600;
      background-color: var(--color-fill-1);
    }

    .compare-dockyard {
      border-top: 1px dashed rgb(var(--arcoblue-3));
      border-left: 0;
    }

    .cell-label {
      display: inline-block;
      flex-shrink: 0;
      margin-top: 2px;
      padding: 1px 8px;
      font-weight: 600;
      font-size: 11px;
      border-radius: 999px;
    }

    .compare-jenkins .cell-label {
      color: var(--color-text-2);
      background-color: var(--color-fill-3);
    }

    .compare-dockyard .cell-label {
      color: #fff;
      background-color: rgb(var(--arcoblue-6));
    }
  }
</style>
