<template id="da-sidebar">
  <div class="da-sidebar-content">
    <div class="da-sidebar-header">
      <div class="da-sidebar-settings-slot">
        <button type="button" class="da-sidebar-settings-button" title="Settings" aria-label="Settings"
          @click="openSettings">&#9881;</button>
      </div>
      <div>DB:</div>
      <div class="da-sidebar-db" :title="store.dbName">{{ store.dbName }}</div>
      <div class="da-sidebar-refresh" title="Reload tables..." @click="refresh">&#8635;</div>
      <div class="da-sidebar-connect" title="Connect..." @click="toggleConnect">&#11139;</div>
    </div>

    <dialog ref="settingsDialog" class="da-sidebar-dialog" aria-labelledby="da-settings-title">
      <div class="da-sidebar-dialog-header">
        <h2 id="da-settings-title">Settings</h2>
        <button type="button" aria-label="Close settings" @click="closeSettings">&#10005;</button>
      </div>
      <div class="da-sidebar-dialog-field">
        <label for="da-theme-select">Theme</label>
        <select id="da-theme-select" :value="store.theme" @change="onThemeChange">
          <option value="dark">Dark</option>
          <option value="light">Light</option>
        </select>
      </div>
      <button type="button" class="da-sidebar-disconnect-btn" @click="disconnect"
        :disabled="!store.dbName || store.disconnecting || store.isLoading">
        {{ store.disconnecting ? 'Disconnecting...' : 'Disconnect database' }}
      </button>
    </dialog>

    <div class="da-sidebar-tables">
      <div v-if="store.isLoading" class="da-sidebar-loader-wrapper">
        <div class="da-sidebar-loader"></div>
      </div>
      <div class="da-sidebar-table" v-for="table in store.tables" :key="table.name"
        :class="{ 'da-sidebar-selected': table.name === selectedTable }"
        @click="selectTable(table)">
        {{ table.name }}
      </div>
    </div>
  </div>
</template>

<script>
app.component("da-sidebar", {
  template: "#da-sidebar",
  data: () => ({
    store: window.daStore
  }),
  computed: {
    selectedTable() {
      return this.store.data ? this.store.data.table : "";
    }
  },
  methods: {
    openSettings() {
      if (this.$refs.settingsDialog && typeof this.$refs.settingsDialog.showModal === "function") {
        this.$refs.settingsDialog.showModal();
      }
    },
    closeSettings() {
      if (this.$refs.settingsDialog && typeof this.$refs.settingsDialog.close === "function") {
        this.$refs.settingsDialog.close();
      }
    },
    onThemeChange(event) {
      this.store.setTheme(event.target.value);
    },
    async disconnect() {
      if (this.store.disconnecting || !this.store.dbName) {
        return;
      }
      if (!confirm("Disconnect from this database? Unsaved edits will be discarded.")) {
        return;
      }
      this.store.disconnecting = true;
      try {
        await this.store.disconnect();
        this.closeSettings();
        window.location.replace("/");
      } catch (e) {
        this.store.disconnecting = false;
        alert("Could not confirm database disconnect. Please try again.");
      }
    },
    toggleConnect() {
      this.store.isTopVisible = !this.store.isTopVisible;
    },
    selectTable(table) {
      if (!this.store.dbName || !table) {
        return;
      }
      this.store.log(`Table: ${table.name}`);
      const params = this.store.getQueryParameters(table.name);
      this.store.getTableData(this.store.dbName, table.name, params);
    },
    refresh() {
      this.store.getTables(this.store.dbName);
    }
  }
});
</script>

<style>
.da-sidebar-content {
  width: 100%;
  height: 100%;
  overflow: hidden;
  display: grid;
  grid-template-rows: auto 1fr;
}

.da-sidebar-header {
  grid-row: 1;
  height: var(--da-header-height);
  line-height: var(--da-header-height);
  border-bottom: 1pt solid var(--da-border);
  display: flex;
  flex-direction: row;
  align-items: center;
  justify-content: center;
}

.da-sidebar-header::after {
  content: "";
  flex: 1 1 0;
}

.da-sidebar-settings-slot {
  flex: 1 1 0;
  min-width: max-content;
  display: flex;
  justify-content: center;
  padding: 0 5pt;
}

.da-sidebar-settings-button {
  font-size: 15pt;
  line-height: 1;
  padding: 2pt;
  border: 0;
  background: transparent;
  cursor: pointer;
}

.da-sidebar-settings-button:hover {
  background: var(--da-button-hover);
}

.da-sidebar-db {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  padding-left: 5pt;
  font-weight: bold;
}

.da-sidebar-refresh,
.da-sidebar-connect {
  padding-left: 10pt;
  font-size: 13pt;
  cursor: pointer;
  user-select: none;
}

.da-sidebar-refresh:hover,
.da-sidebar-connect:hover {
  font-weight: bold;
}

.da-sidebar-tables {
  grid-row: 2;
  cursor: pointer;
  overflow-y: auto;
  position: relative;
}

.da-sidebar-table {
  padding: 1pt 4pt;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.da-sidebar-table:nth-child(even) {
  background-color: var(--da-even);
}

.da-sidebar-table:nth-child(odd) {
  background-color: var(--da-odd);
}

.da-sidebar-table:hover {
  background-color: var(--da-hover);
}

.da-sidebar-selected {
  font-weight: bold;
  background-color: var(--da-highlight) !important;
}

.da-sidebar-dialog {
  color: var(--da-text);
  background: var(--da-background);
  border: 1px solid var(--da-border);
  border-radius: 6px;
  padding: 18px;
  min-width: 260px;
  box-shadow: 0 8px 28px rgba(0, 0, 0, 0.4);
}

.da-sidebar-dialog::backdrop {
  background: rgba(0, 0, 0, 0.6);
}

.da-sidebar-dialog-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 30px;
}

.da-sidebar-dialog-header h2 {
  margin: 0;
  font-size: 1.15em;
}

.da-sidebar-dialog-field {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 30px;
  margin: 24px 0;
}

.da-sidebar-dialog button,
.da-sidebar-dialog select {
  padding: 5px 8px;
  border: 1px solid var(--da-border);
  border-radius: 3px;
}

.da-sidebar-dialog button:not(:disabled) {
  cursor: pointer;
}

.da-sidebar-disconnect-btn {
  width: 100%;
}

.da-sidebar-loader-wrapper {
  position: fixed;
  inset: 0;
  pointer-events: none;
  z-index: 1000;
}

.da-sidebar-loader {
  position: relative;
  margin: auto;
  top: 40%;
  width: 40pt;
  height: 40pt;
}

.da-sidebar-loader::after {
  content: " ";
  display: block;
  width: 32pt;
  height: 32pt;
  margin: 8px;
  border-radius: 50%;
  border: 6px solid var(--da-text);
  border-color: var(--da-text) transparent var(--da-text) transparent;
  animation: da-sidebar-spin 1.2s linear infinite;
}

@keyframes da-sidebar-spin {
  0% {
    transform: rotate(0deg);
  }
  100% {
    transform: rotate(360deg);
  }
}
</style>
