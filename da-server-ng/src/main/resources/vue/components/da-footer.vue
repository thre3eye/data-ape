<template id="da-footer">
  <div class="da-footer-content" :class="isSlim ? 'da-footer-slim' : 'da-footer-tall'">
    <div class="da-footer-status-left">
      <span v-if="store.db" class="da-footer-badge"
        :class="store.canWrite ? 'da-footer-badge-write' : 'da-footer-badge-ro'"
        :title="store.canWrite ? 'Database writes enabled for this session' : 'Server is in read-only mode'">
        {{ store.canWrite ? 'Write-Enabled' : 'Read-Only' }}
      </span>
    </div>

    <div v-if="data && data.querySize >= 0" class="da-footer-pagination">
      <div class="da-footer-total-lbl">Total:</div>
      <div class="da-footer-total-val">{{ data.querySize }}</div>
      <div class="da-footer-page-lbl">Page:</div>
      <div class="da-footer-page-val">
        <button type="button" class="da-btn da-footer-page-btn" :disabled="page <= 1"
          @click="goPage(page - 1)" title="Previous page">&#8249;</button>
        <input class="da-footer-page-inp" type="number" v-model.number="page"
          @keyup.enter="setPaging" min="1" :max="pageCount" aria-label="Page number" />
        <span>/ {{ pageCount }}</span>
        <button type="button" class="da-btn da-footer-page-btn" :disabled="page >= pageCount"
          @click="goPage(page + 1)" title="Next page">&#8250;</button>
      </div>
      <div class="da-footer-page-size-lbl">Page Size:</div>
      <div class="da-footer-page-size-val">
        <input class="da-footer-page-size-inp" type="number" v-model.number="pageSize"
          @keyup.enter="setPaging" min="1" max="200" aria-label="Page size" />
      </div>

      <div class="da-footer-filler">&#65372;</div>

      <div class="da-footer-export-btn">
        <button type="button" class="da-btn da-footer-action-btn" @click="exportCsv"
          title="Copy CSV to Clipboard">&#9986;</button>
      </div>
    </div>

    <div class="da-footer-messages" :class="'da-footer-msg-' + store.message.level">
      {{ store.message.text }}
    </div>

    <div class="da-footer-panel-btn">
      <button type="button" class="da-btn da-footer-panel-toggle" @click="isSlim = !isSlim"
        :title="(isSlim ? 'Show' : 'Hide') + ' settings...'">
        {{ isSlim ? '&#9650;' : '&#9660;' }}
      </button>
    </div>

    <div v-if="!isSlim" class="da-footer-decimals">
      <div class="da-footer-settings-lbl">Settings:</div>
      <div class="da-footer-decimals-lbl">decimals:</div>
      <div class="da-footer-decimals-val">
        <input class="da-footer-decimals-inp" type="number" min="0" v-model.number="decimals"
          @keyup.enter="setDecimals" @change="setDecimals" aria-label="Decimal digits" />
      </div>
    </div>
  </div>
</template>

<script>
app.component("da-footer", {
  template: "#da-footer",
  data: () => ({
    store: window.daStore,
    page: 1,
    pageCount: 1,
    pageSize: 50,
    decimals: window.daStore.decimalDigits,
    isSlim: true
  }),
  computed: {
    data() {
      return this.store.data;
    }
  },
  watch: {
    "store.data"(newData) {
      if (!newData || newData.querySize < 0) {
        return;
      }
      this.page = newData.page;
      this.pageSize = newData.pageSize;
      this.pageCount = Math.max(1, Math.ceil(newData.querySize / Math.max(1, newData.pageSize)));
      this.decimals = this.store.decimalDigits;
    },
    "store.decimalDigits"(val) {
      this.decimals = val;
    }
  },
  methods: {
    goPage(targetPage) {
      this.page = targetPage;
      this.setPaging();
    },
    setPaging() {
      if (!this.data) {
        return;
      }
      let nextPage = Number(this.page);
      if (!Number.isFinite(nextPage) || nextPage < 1) {
        nextPage = 1;
      } else if (nextPage > this.pageCount) {
        nextPage = this.pageCount;
      }
      this.page = Math.floor(nextPage);

      let nextSize = Number(this.pageSize);
      if (!Number.isFinite(nextSize) || nextSize < 1) {
        nextSize = 50;
      }
      this.pageSize = Math.min(200, Math.floor(nextSize));

      const params = this.store.getQueryParameters(this.data.table);
      params.page = this.page;
      params.pageSize = this.pageSize;
      this.store.getTableData(this.data.db, this.data.table, params);
    },
    setDecimals() {
      this.store.setDecimalDigits(this.decimals);
    },
    exportCsv() {
      if (!this.data) {
        return;
      }
      const headers = this.store.getActiveHeaders();
      const csvEscape = val => {
        if (val == null) {
          return "";
        }
        const str = typeof val === "object" ? JSON.stringify(val) : String(val);
        return str.replace(/"/g, '""');
      };
      const csv = [`"${headers.map(csvEscape).join('","')}"`];
      for (let rowIdx = 0; rowIdx < this.data.dataSize; rowIdx++) {
        const row = headers.map(h => {
          const col = this.store.getColumnData(h);
          return csvEscape(col ? col[rowIdx] : "");
        });
        csv.push(`"${row.join('","')}"`);
      }
      this.store.copyText(csv.join("\r\n"), "Data copied to clipboard");
    }
  }
});
</script>

<style>
.da-footer-slim {
  height: var(--da-footer-height);
}

.da-footer-tall {
  height: auto;
}

.da-footer-content {
  width: 100%;
  display: grid;
  grid-template-columns: auto 1fr auto 40pt;
  grid-template-rows: var(--da-footer-height) auto;
  align-items: center;
  overflow: hidden;
  padding: 0 6pt;
  column-gap: 8pt;
}

.da-footer-status-left {
  grid-column: 1;
  grid-row: 1;
  display: flex;
  align-items: center;
}

.da-footer-badge {
  display: inline-block;
  padding: 1pt 6pt;
  border-radius: 3pt;
  font-size: 11px;
  font-weight: bold;
  line-height: 16pt;
  border: 1px solid var(--da-border);
  white-space: nowrap;
}

.da-footer-badge-ro {
  color: var(--da-text);
  background-color: var(--da-control);
}

.da-footer-badge-write {
  color: var(--da-warning);
  background-color: var(--da-control);
  border-color: var(--da-warning);
}

.da-footer-pagination {
  grid-column: 2;
  grid-row: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8pt;
  white-space: nowrap;
}

.da-footer-filler {
  text-align: center;
  color: var(--da-border);
}

.da-footer-total-val {
  text-align: right;
  font-weight: bold;
}

.da-footer-page-val {
  display: inline-flex;
  align-items: center;
  gap: 4pt;
}

.da-footer-page-btn {
  width: 16pt;
  height: 16pt;
  font-size: 13pt;
  line-height: 1;
}

.da-footer-page-inp,
.da-footer-page-size-inp {
  width: 42pt;
  text-align: center;
}

.da-footer-export-btn {
  display: flex;
  align-items: center;
  justify-content: center;
}

.da-footer-action-btn {
  width: 18pt;
  height: 18pt;
  font-size: 12pt;
}

.da-footer-messages {
  grid-column: 3;
  grid-row: 1;
  padding-right: 6pt;
  text-align: right;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.da-footer-msg-default {
  color: var(--da-success);
}

.da-footer-msg-error {
  color: var(--da-error);
}

.da-footer-msg-warn {
  color: var(--da-warning);
}

.da-footer-panel-btn {
  grid-row: 1;
  grid-column: 4;
  display: flex;
  align-items: center;
  justify-content: center;
}

.da-footer-panel-toggle {
  width: 16pt;
  height: 16pt;
  font-size: 11pt;
}

.da-footer-decimals {
  grid-column: 1 / -1;
  grid-row: 2;
  display: grid;
  grid-template-columns: 100pt 60pt 40pt auto;
  column-gap: 8pt;
  align-items: center;
  border-top: 1px solid var(--da-border);
  background-color: var(--da-odd);
  padding: 2pt 0;
}

.da-footer-settings-lbl {
  padding-left: 10pt;
  font-weight: bold;
}

.da-footer-decimals-inp {
  width: 34pt;
  text-align: center;
}
</style>
