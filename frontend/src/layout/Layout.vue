<template>
  <el-container class="zr-layout">
    <el-aside width="210px" class="zr-aside">
      <div class="zr-logo">
        <div class="zr-logo-mark"><el-icon><Document /></el-icon></div>
        <div>
          <div class="zr-logo-title">企业知识库</div>
          <div class="zr-logo-sub">问答与溯源系统</div>
        </div>
      </div>
      <el-menu :default-active="$route.path" router class="zr-menu" background-color="#ffffff" text-color="#374151" active-text-color="#2563EB">
        <el-menu-item index="/dashboard"><el-icon><DataAnalysis /></el-icon><span>工作台</span></el-menu-item>
        <el-menu-item index="/documents"><el-icon><FolderOpened /></el-icon><span>文档管理</span></el-menu-item>
        <el-menu-item index="/ask"><el-icon><ChatDotRound /></el-icon><span>智能问答</span></el-menu-item>
        <el-menu-item index="/retrieval"><el-icon><Search /></el-icon><span>检索调试</span></el-menu-item>
        <el-menu-item index="/evaluation"><el-icon><TrendCharts /></el-icon><span>评测中心</span></el-menu-item>
      </el-menu>
      <div class="zr-aside-foot">混合检索 · 引用溯源 · 边界拒答</div>
    </el-aside>
    <el-container>
      <el-header class="zr-header">
        <div class="zr-crumb">{{ $route.meta.title || '工作台' }}</div>
        <div class="zr-header-right">
          <el-tag type="success" size="small" effect="plain">引用溯源已启用</el-tag>
        </div>
      </el-header>
      <el-main class="zr-main"><router-view /></el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.zr-layout { height: 100vh; }
.zr-aside { background: #fff; border-right: 1px solid #e5e7eb; display: flex; flex-direction: column; }
.zr-logo { display: flex; align-items: center; gap: 10px; padding: 18px 16px; border-bottom: 1px solid #f0f1f4; }
.zr-logo-mark { width: 36px; height: 36px; border-radius: 9px; background: #2563EB; color: #fff; display: flex; align-items: center; justify-content: center; font-size: 18px; }
.zr-logo-title { font-size: 14px; font-weight: 600; }
.zr-logo-sub { font-size: 11px; color: #6b7280; margin-top: 2px; }
.zr-menu { border-right: none; flex: 1; padding-top: 8px; }
.zr-aside-foot { padding: 14px 16px; font-size: 11px; color: #9ca3af; border-top: 1px solid #f0f1f4; }
.zr-header { background: #fff; border-bottom: 1px solid #e5e7eb; display: flex; align-items: center; justify-content: space-between; padding: 0 20px; height: 56px; }
.zr-crumb { font-size: 15px; font-weight: 600; }
.zr-header-right { display: flex; align-items: center; gap: 14px; }
.zr-main { background: #f5f7fa; overflow-y: auto; }
</style>
