<template id="da-data">
  <div class="da-data-root" ref="root">
    <div class="da-data-table-pane" :style="tablePaneStyle">
      <table v-if="data" class="da-data-table">
        <thead>
          <tr>
            <th v-for="header in activeHeaders" :key="header" ref="headerCells"
              :data-header="header" :style="colHeaderStyle(header)" draggable="true"
              @dragstart="onDragStart($event, header)" @dragover.prevent
              @drop.prevent="onDrop($event, header)"
              @contextmenu.prevent="openHeaderContextMenu($event, header)">
              <div class="da-data-header-cell" :title="header">{{ header }}</div>
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="rowIdx in rowIndices" :key="rowIdx"
            @dblclick="viewRow(rowIdx)"
            @contextmenu.prevent="openDataContextMenu($event, rowIdx)"
            :class="{ 'da-data-row-selected': store.selection && data.table === store.selection.table && store.selection.idx === rowIdx }">
            <td v-for="header in activeHeaders" :key="header" @click="selectCell(getCellValue(header, rowIdx))">
              <div class="da-data-cell" :class="[store.getColumnType(header), { 'da-data-highlight': isHighlighted(getCellValue(header, rowIdx)) }]">
                {{ store.formatCell(getCellValue(header, rowIdx), header) }}
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <template v-if="store.selection">
      <div class="da-data-vsplit" role="separator" aria-orientation="horizontal"
        title="Drag to resize document panel" @pointerdown="startVerticalDrag"></div>

      <div class="da-data-detail-pane" :style="{ height: detailHeight + 'px' }">
        <div class="da-data-detail-toolbar">
          <button type="button" class="da-btn da-data-detail-btn da-data-copy-btn"
            title="Copy JSON to clipboard" @click="copySelectionJson">Copy JSON</button>
          <button v-if="store.canWrite && store.originalDocument" type="button"
            class="da-btn da-data-detail-btn" title="Save..." @click="saveDataView">&#10004;</button>
          <button type="button" class="da-btn da-data-detail-btn" title="Close"
            @click="closeDataView">&#10006;</button>
        </div>
        <textarea class="da-data-detail-textarea" v-model="store.selectionText"
          spellcheck="false" autocomplete="off" autocapitalize="off" autocorrect="off"
          :readonly="!store.canWrite || !store.originalDocument"></textarea>
      </div>
    </template>

    <div v-if="headerMenu.visible" class="da-data-ctx-menu"
      :style="{ left: headerMenu.x + 'px', top: headerMenu.y + 'px' }" @click.stop>
      <div class="da-data-ctx-item" @click="hideHeader(headerMenu.header)">
        Hide '{{ headerMenu.header }}'
      </div>
      <div v-if="hiddenColumns.length > 0" class="da-data-ctx-item da-data-ctx-has-sub"
        @mouseenter="headerMenu.restoreOpen = true" @click="headerMenu.restoreOpen = !headerMenu.restoreOpen">
        <span>Restore...</span>
        <span class="da-data-ctx-arrow">&#9656;</span>
        <div v-if="headerMenu.restoreOpen" class="da-data-ctx-submenu">
          <div class="da-data-ctx-item" @click="restoreColumn(null)">ALL</div>
          <div v-for="col in hiddenColumns" :key="col" class="da-data-ctx-item"
            @click="restoreColumn(col)">'{{ col }}'</div>
        </div>
      </div>
      <div class="da-data-ctx-item" @click="resetColumnWidths()">
        Reset column widths
      </div>
    </div>

    <div v-if="dataMenu.visible" class="da-data-ctx-menu"
      :style="{ left: dataMenu.x + 'px', top: dataMenu.y + 'px' }" @click.stop>
      <div class="da-data-ctx-item" @click="viewRow(dataMenu.rowIdx)">View...</div>
      <div v-if="store.canWrite" class="da-data-ctx-item da-data-ctx-danger"
        @click="deleteRow(dataMenu.rowIdx)">Archive and delete...</div>
    </div>
  </div>
</template>

<script>
app.component("da-data", {
  template: "#da-data",
  data: () => ({
    store: window.daStore,
    draggedHeader: null,
    colMinWidths: {},
    detailHeight: 220,
    isDraggingVertical: false,
    headerMenu: {
      visible: false,
      x: 0,
      y: 0,
      header: "",
      restoreOpen: false
    },
    dataMenu: {
      visible: false,
      x: 0,
      y: 0,
      rowIdx: -1
    }
  }),
  computed: {
    data() {
      return this.store.data;
    },
    activeHeaders() {
      return this.store.getActiveHeaders();
    },
    hiddenColumns() {
      return this.store.getHiddenColumns();
    },
    rowIndices() {
      const size = this.data && this.data.dataSize > 0 ? this.data.dataSize : 0;
      return Array.from({ length: size }, (_, i) => i);
    },
    tablePaneStyle() {
      if (this.store.selection) {
        return { flex: "1 1 0", minHeight: "80px" };
      }
      return { flex: "1 1 0", height: "100%" };
    }
  },
  watch: {
    "store.dbName"() {
      this.colMinWidths = {};
    },
    "store.data"() {
      this.recordColumnMinWidths();
    },
    activeHeaders() {
      this.recordColumnMinWidths();
    }
  },
  mounted() {
    window.addEventListener("click", this.closeMenus);
    window.addEventListener("keydown", this.onWindowKeydown);
    this.recordColumnMinWidths();
  },
  beforeUnmount() {
    window.removeEventListener("click", this.closeMenus);
    window.removeEventListener("keydown", this.onWindowKeydown);
    window.removeEventListener("pointermove", this.onVerticalDrag);
    window.removeEventListener("pointerup", this.stopVerticalDrag);
    window.removeEventListener("pointercancel", this.stopVerticalDrag);
  },
  methods: {
    getCellValue(header, rowIdx) {
      const col = this.store.getColumnData(header);
      return col ? col[rowIdx] : undefined;
    },
    isHighlighted(val) {
      if (val == null || this.store.highlight == null) {
        return false;
      }
      const norm = v => (typeof v === "object" && v !== null ? JSON.stringify(v) : String(v));
      return norm(val) === norm(this.store.highlight);
    },
    selectCell(val) {
      if (!this.data) {
        return;
      }
      this.store.highlight = val;
      const params = this.store.getQueryParameters(this.data.table);
      params.highlight = typeof val === "object" && val !== null ? JSON.stringify(val) : (val != null ? String(val) : undefined);
      this.store.updateBrowserUrl();
    },
    onDragStart(event, header) {
      this.draggedHeader = header;
      if (event.dataTransfer) {
        event.dataTransfer.setData("text/plain", header);
      }
    },
    onDrop(event, dstHeader) {
      const srcKey = (event.dataTransfer && event.dataTransfer.getData("text/plain")) || this.draggedHeader;
      this.draggedHeader = null;
      if (!srcKey || !dstHeader || srcKey === dstHeader) {
        return;
      }
      this.store.swapColumns(srcKey, dstHeader);
    },
    closeMenus() {
      this.headerMenu.visible = false;
      this.headerMenu.restoreOpen = false;
      this.dataMenu.visible = false;
    },
    onWindowKeydown(event) {
      if (event.key === "Escape") {
        this.closeMenus();
      }
    },
    openHeaderContextMenu(event, header) {
      if (!this.data) {
        return;
      }
      this.closeMenus();
      this.headerMenu = {
        visible: true,
        x: Math.max(4, Math.min(window.innerWidth - 180, event.clientX - 4)),
        y: Math.max(4, Math.min(window.innerHeight - 100, event.clientY - 4)),
        header,
        restoreOpen: false
      };
    },
    openDataContextMenu(event, rowIdx) {
      if (!this.data) {
        return;
      }
      this.closeMenus();
      this.dataMenu = {
        visible: true,
        x: Math.max(4, Math.min(window.innerWidth - 180, event.clientX - 4)),
        y: Math.max(4, Math.min(window.innerHeight - 100, event.clientY - 4)),
        rowIdx
      };
    },
    hideHeader(header) {
      this.store.hideColumn(header);
      this.closeMenus();
    },
    restoreColumn(col) {
      this.store.viewColumn(col || undefined);
      this.closeMenus();
    },
    colHeaderStyle(header) {
      const table = this.data && this.data.table;
      const w = table && this.colMinWidths[table] ? this.colMinWidths[table][header] : 0;
      return w > 0 ? { minWidth: w + "px" } : {};
    },
    recordColumnMinWidths() {
      this.$nextTick(() => {
        if (!this.data || !this.data.table) {
          return;
        }
        const table = this.data.table;
        const cells = this.$refs.headerCells;
        if (!cells) {
          return;
        }
        const list = Array.isArray(cells) ? cells : [cells];
        if (!this.colMinWidths[table]) {
          this.colMinWidths[table] = {};
        }
        const tableWidths = this.colMinWidths[table];
        for (const th of list) {
          if (!th || !th.getAttribute) {
            continue;
          }
          const header = th.getAttribute("data-header");
          if (!header) {
            continue;
          }
          const rect = th.getBoundingClientRect();
          const measured = Math.min(400, Math.ceil(rect.width));
          if (measured > 0) {
            const prev = tableWidths[header] || 0;
            if (measured > prev) {
              tableWidths[header] = measured;
            }
          }
        }
      });
    },
    resetColumnWidths() {
      if (this.data && this.data.table) {
        delete this.colMinWidths[this.data.table];
      }
      const cells = this.$refs.headerCells;
      if (cells) {
        const list = Array.isArray(cells) ? cells : [cells];
        for (const th of list) {
          if (th && th.style) {
            th.style.width = "";
          }
        }
      }
      this.closeMenus();
    },
    buildRowObject(rowIdx) {
      const obj = {};
      if (!this.data) {
        return obj;
      }
      this.data.headers.forEach((header, headerIdx) => {
        const col = this.data.data[headerIdx];
        if (col) {
          obj[header] = col[rowIdx];
        }
      });
      return obj;
    },
    async viewRow(rowIdx) {
      this.closeMenus();
      if (!this.data || rowIdx < 0) {
        return;
      }
      const obj = this.buildRowObject(rowIdx);
      const current = this.data;
      if (this.store.canWrite && this.store.isDocumentId(obj._id)) {
        const doc = await this.store.getDocument(current.db, current.table, obj._id);
        if (doc !== null && this.store.data === current) {
          this.store.selection = { table: current.table, idx: rowIdx, data: obj };
          this.store.originalDocument = doc;
          this.store.selectionText = JSON.stringify(JSON.parse(doc), null, 2);
        }
      } else {
        this.store.selection = { table: current.table, idx: rowIdx, data: obj };
        this.store.originalDocument = null;
        this.store.selectionText = JSON.stringify(obj, null, 2);
      }
    },
    async deleteRow(rowIdx) {
      this.closeMenus();
      if (!this.data || rowIdx < 0) {
        return;
      }
      const obj = this.buildRowObject(rowIdx);
      const id = obj._id;
      if (!this.store.canWrite || !this.store.isDocumentId(id)) {
        alert("Deleting requires a nonempty string or ObjectId _id and enabled writes.");
        return;
      }
      const current = this.data;
      if (!confirm("Archive and delete this database record?")) {
        return;
      }
      try {
        const result = await this.store.deleteRecord(current.db, current.table, id);
        if (result) {
          if (this.store.selection && this.store.selection.idx === rowIdx) {
            this.closeDataView();
          }
          await this.store.getTableData(
            current.db,
            current.table,
            this.store.getQueryParameters(current.table)
          );
        } else {
          alert("Document was not found. Refresh and verify.");
        }
      } catch (e) {
        alert(e && e.message ? e.message : "Delete failed or its outcome is unknown. Verify both collections.");
      }
    },
    async saveDataView() {
      if (!this.store.canWrite || !this.data || !this.store.originalDocument || !this.store.selectionText) {
        return;
      }
      try {
        JSON.parse(this.store.selectionText);
      } catch (e) {
        alert("Invalid JSON");
        return;
      }
      const current = this.data;
      if (!confirm("Replace this database record?")) {
        return;
      }
      const result = await this.store.saveRecord(
        current.db,
        current.table,
        this.store.originalDocument,
        this.store.selectionText
      );
      if (result) {
        this.closeDataView();
        await this.store.getTableData(
          current.db,
          current.table,
          this.store.getQueryParameters(current.table)
        );
      } else {
        alert("Save failed or the record changed. Refresh and try again.");
      }
    },
    closeDataView() {
      this.store.selection = null;
      this.store.selectionText = "";
      this.store.originalDocument = null;
    },
    copySelectionJson() {
      if (!this.store.selectionText) {
        return;
      }
      this.store.copyText(this.store.selectionText, "JSON copied to clipboard");
    },
    startVerticalDrag(event) {
      event.preventDefault();
      this.isDraggingVertical = true;
      window.addEventListener("pointermove", this.onVerticalDrag);
      window.addEventListener("pointerup", this.stopVerticalDrag);
      window.addEventListener("pointercancel", this.stopVerticalDrag);
    },
    onVerticalDrag(event) {
      if (!this.isDraggingVertical || !this.$refs.root) {
        return;
      }
      const rect = this.$refs.root.getBoundingClientRect();
      const maxHeight = Math.max(120, rect.height - 100);
      const nextHeight = Math.min(maxHeight, Math.max(90, rect.bottom - event.clientY));
      this.detailHeight = Math.round(nextHeight);
    },
    stopVerticalDrag() {
      this.isDraggingVertical = false;
      window.removeEventListener("pointermove", this.onVerticalDrag);
      window.removeEventListener("pointerup", this.stopVerticalDrag);
      window.removeEventListener("pointercancel", this.stopVerticalDrag);
    }
  }
});
</script>

<style>
.da-data-root {
  display: flex;
  flex-direction: column;
  height: 100%;
  width: 100%;
  min-height: 0;
  overflow: hidden;
  position: relative;
}

.da-data-table-pane {
  width: 100%;
  overflow: auto;
  min-height: 0;
}

.da-data-table {
  width: max-content;
  border-collapse: separate;
  border-spacing: 0;
}

.da-data-table thead th {
  position: sticky;
  top: 0;
  z-index: 2;
  resize: horizontal;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  background-color: var(--da-header);
  padding: 0 4pt;
  cursor: grab;
  user-select: none;
}

.da-data-header-cell {
  max-width: 70pt;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.da-data-table td {
  padding: 0 4pt;
}

.da-data-table tbody tr:nth-child(even) {
  background-color: var(--da-even);
}

.da-data-table tbody tr:nth-child(odd) {
  background-color: var(--da-odd);
}

.da-data-table tbody tr:hover {
  background-color: var(--da-hover);
}

.da-data-table tbody tr.da-data-row-selected {
  font-weight: bold;
  background-color: var(--da-highlight) !important;
}

.da-data-table tbody tr.da-data-row-selected .da-data-highlight {
  background-color: var(--da-highlight-strong) !important;
}

.da-data-highlight {
  background-color: var(--da-highlight);
}

.da-data-cell.ArrayList,
.da-data-cell.Document,
.da-data-cell.array,
.da-data-cell.object {
  max-width: 100pt;
  text-align: left;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.da-data-cell.Double,
.da-data-cell.double,
.da-data-cell.Integer,
.da-data-cell.Long,
.da-data-cell.int,
.da-data-cell.long {
  text-align: right;
}

.da-data-cell.String,
.da-data-cell.string {
  text-align: left;
}

.da-data-vsplit {
  flex: 0 0 6px;
  background-color: var(--da-border);
  cursor: row-resize;
  user-select: none;
  touch-action: none;
}

.da-data-vsplit:hover {
  background-color: #78aee2;
}

.da-data-detail-pane {
  flex: 0 0 auto;
  position: relative;
  display: flex;
  flex-direction: column;
  min-height: 80px;
  overflow: hidden;
  background-color: var(--da-control);
}

.da-data-detail-toolbar {
  position: absolute;
  top: 4pt;
  right: 8pt;
  z-index: 5;
  display: flex;
  align-items: center;
  gap: 4pt;
}

.da-data-detail-btn {
  min-width: 16pt;
  height: 16pt;
  padding: 0 4pt;
  font-size: 11px;
  border-radius: 4pt;
}

.da-data-copy-btn {
  font-size: 11px;
}

.da-data-detail-textarea {
  width: 100%;
  height: 100%;
  border: none;
  padding: 6pt 10pt;
  resize: none;
  overflow: auto;
  font-family: "Roboto Mono", monospace;
}

.da-data-ctx-menu {
  position: fixed;
  z-index: 200;
  min-width: 140px;
  background-color: var(--da-menu);
  color: var(--da-text);
  border: 1px solid var(--da-border);
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.4);
  font-size: 13px;
  user-select: none;
}

.da-data-ctx-item {
  position: relative;
  padding: 5px 12px;
  cursor: pointer;
  white-space: nowrap;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.da-data-ctx-item:hover {
  background-color: var(--da-menu-hover);
  font-weight: bold;
}

.da-data-ctx-danger {
  color: var(--da-error);
}

.da-data-ctx-arrow {
  font-size: 10px;
}

.da-data-ctx-submenu {
  position: absolute;
  top: -1px;
  left: 100%;
  min-width: 120px;
  max-height: 280px;
  overflow-y: auto;
  background-color: var(--da-menu);
  border: 1px solid var(--da-border);
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.4);
  z-index: 201;
}
</style>
