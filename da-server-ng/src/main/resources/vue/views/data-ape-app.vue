<template id="data-ape-app">
  <div class="da-app-shell">
    <div class="da-app-top">
      <da-top></da-top>
    </div>

    <div v-if="store.configNotice" class="da-app-config-banner" role="status">
      <span class="da-app-config-banner-text">{{ store.configNotice }}</span>
      <button type="button" class="da-btn da-app-config-banner-close" title="Dismiss notice"
        aria-label="Dismiss notice" @click="store.dismissConfigNotice()">&#10005;</button>
    </div>

    <div class="da-app-workspace" ref="workspace">
      <aside class="da-app-sidebar" :style="{ width: sidebarWidth + 'px' }">
        <da-sidebar></da-sidebar>
      </aside>

      <div class="da-app-splitter" role="separator" aria-orientation="vertical"
        title="Drag to resize sidebar" @pointerdown="startSplitDrag"></div>

      <main class="da-app-main">
        <div class="da-app-header">
          <da-header></da-header>
        </div>
        <div class="da-app-data">
          <da-data></da-data>
        </div>
        <div class="da-app-footer">
          <da-footer></da-footer>
        </div>
      </main>
    </div>
  </div>
</template>

<script>
app.component("data-ape-app", {
  template: "#data-ape-app",
  data: () => ({
    store: window.daStore,
    sidebarWidth: 200,
    isDraggingSplit: false
  }),
  mounted() {
    this.store.processWebQueryFromLocation();
  },
  beforeUnmount() {
    window.removeEventListener("pointermove", this.onSplitDrag);
    window.removeEventListener("pointerup", this.stopSplitDrag);
    window.removeEventListener("pointercancel", this.stopSplitDrag);
  },
  methods: {
    startSplitDrag(event) {
      event.preventDefault();
      this.isDraggingSplit = true;
      window.addEventListener("pointermove", this.onSplitDrag);
      window.addEventListener("pointerup", this.stopSplitDrag);
      window.addEventListener("pointercancel", this.stopSplitDrag);
    },
    onSplitDrag(event) {
      if (!this.isDraggingSplit || !this.$refs.workspace) {
        return;
      }
      const rect = this.$refs.workspace.getBoundingClientRect();
      const maxSidebar = Math.max(140, rect.width - 280);
      const nextWidth = Math.min(maxSidebar, Math.max(120, event.clientX - rect.left));
      this.sidebarWidth = Math.round(nextWidth);
    },
    stopSplitDrag() {
      this.isDraggingSplit = false;
      window.removeEventListener("pointermove", this.onSplitDrag);
      window.removeEventListener("pointerup", this.stopSplitDrag);
      window.removeEventListener("pointercancel", this.stopSplitDrag);
    }
  }
});
</script>

<style>
.da-app-shell {
  display: flex;
  flex-direction: column;
  height: 100%;
  width: 100%;
  min-height: 0;
  overflow: hidden;
  color: var(--da-text);
  background-color: var(--da-background);
}

.da-app-top {
  flex: 0 0 auto;
}

.da-app-config-banner {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8pt;
  padding: 3pt 10pt;
  font-size: 12px;
  border-bottom: 1pt solid var(--da-border);
  background-color: var(--da-even);
  color: var(--da-warning);
}

.da-app-config-banner-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.da-app-config-banner-close {
  width: 16pt;
  height: 16pt;
  font-size: 11px;
  flex: 0 0 auto;
}

.da-app-workspace {
  flex: 1 1 0;
  min-height: 0;
  display: flex;
  flex-direction: row;
  overflow: hidden;
}

.da-app-sidebar {
  flex: 0 0 auto;
  height: 100%;
  overflow: hidden;
}

.da-app-splitter {
  flex: 0 0 6px;
  background-color: var(--da-border);
  cursor: col-resize;
  user-select: none;
  touch-action: none;
}

.da-app-splitter:hover {
  background-color: #78aee2;
}

.da-app-main {
  flex: 1 1 0;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
  display: grid;
  grid-template-rows: auto 1fr auto;
}

.da-app-header {
  grid-row: 1;
  border-bottom: 1pt solid var(--da-border);
  line-height: var(--da-header-height);
  min-width: 0;
}

.da-app-data {
  grid-row: 2;
  min-height: 0;
  min-width: 0;
  overflow: hidden;
}

.da-app-footer {
  grid-row: 3;
  border-top: 1pt solid var(--da-border);
  line-height: var(--da-footer-height);
  min-width: 0;
}
</style>
