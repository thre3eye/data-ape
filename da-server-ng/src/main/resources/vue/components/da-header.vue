<template id="da-header">
  <div class="da-header-content" :class="(isSlim && !aiOpen) ? 'da-header-slim' : 'da-header-tall'">
    <div v-if="data && data.table" class="da-header-selection">
      <div class="da-header-table-lbl" style="grid-row: 1;">Table:</div>
      <div class="da-header-table-val" style="grid-row: 1;" :title="data.table">{{ data.table }}</div>

      <div class="da-header-filler da-header-filler-1">&#65372;</div>

      <div class="da-header-find-lbl">Select:</div>
      <template v-for="(find, i) in select" :key="'sel-' + i">
        <div class="da-header-find-key" :style="{ gridRow: i + 1 }">
          <select v-model="find.key" :title="find.key" @change="onChangeSelect(i, $event.target.value)">
            <option :value="selectNull.key">--All--</option>
            <option v-for="header in headers" :key="header" :value="header">{{ header }}</option>
          </select>
        </div>
        <div class="da-header-find-op" :style="{ gridRow: i + 1 }">
          <select v-if="find.key !== selectNull.key" v-model="find.op"
            @change="onChangeSelect(i, $event.target.value)">
            <option v-for="op in findOperators" :key="op[1]" :value="op[1]">{{ op[0] }}</option>
          </select>
        </div>
        <div class="da-header-find-val" :style="{ gridRow: i + 1 }">
          <input v-if="find.key !== selectNull.key && !selectNoVal.includes(find.op)"
            class="da-header-find-inp" type="text" v-model="find.val"
            spellcheck="false" autocomplete="off" autocapitalize="off" autocorrect="off"
            @keyup="onChangeSelect(i, $event.target.value, $event)" @keyup.enter="submit" />
        </div>
        <div v-if="selectNull.key !== select[0].key" class="da-header-select-btn"
          :style="{ gridRow: i + 1 }" :title="(i === 0 ? 'Add' : 'Remove') + ' select...'">
          <button type="button" class="da-btn da-header-mini-btn" @click="addSelect(i)">
            {{ i === 0 ? '&#8853;' : '&#8854;' }}
          </button>
        </div>
      </template>

      <div class="da-header-filler da-header-filler-2">&#65372;</div>

      <div class="da-header-sort-lbl">Sort:</div>
      <template v-for="(srt, i) in sort" :key="'srt-' + i">
        <div class="da-header-sort-key" :style="{ gridRow: i + 1 }">
          <select v-model="srt.key" :title="srt.key" @change="onChangeSort(i, $event.target.value)">
            <option :value="sortNull.key">--None--</option>
            <option v-for="header in headers" :key="header" :value="header">{{ header }}</option>
          </select>
        </div>
        <div class="da-header-sort-op" :style="{ gridRow: i + 1 }">
          <select v-if="srt.key !== sortNull.key" v-model="srt.dir"
            @change="onChangeSort(i, $event.target.value)">
            <option v-for="op in sortOperators" :key="op[1]" :value="op[1]">{{ op[0] }}</option>
          </select>
        </div>
        <div v-if="sortNull.key !== sort[0].key" class="da-header-sort-btn"
          :style="{ gridRow: i + 1 }" :title="(i === 0 ? 'Add' : 'Remove') + ' sort...'">
          <button type="button" class="da-btn da-header-mini-btn" @click="addSort(i)">
            {{ i === 0 ? '&#8853;' : '&#8854;' }}
          </button>
        </div>
      </template>

      <div class="da-header-filler da-header-filler-3">&#65372;</div>

      <div class="da-header-copy-btn">
        <button type="button" class="da-btn da-header-action-btn" @click="copyQuery" title="Copy MQL">&#128203;</button>
      </div>
      <div class="da-header-submit-btn">
        <button type="button" class="da-btn da-header-action-btn" @click="submit" title="Execute query...">&#8658;</button>
      </div>
      <div v-if="store.aiEnabled" class="da-header-ai-btn">
        <button type="button" class="da-btn da-header-action-btn da-header-ai-toggle"
          :class="{ 'da-header-ai-active': aiOpen }"
          @click="toggleAi" title="AI query helper">AI</button>
      </div>

      <div v-if="select.length > 1 || sort.length > 1 || queryStr || sortStr" class="da-header-panel-btn">
        <button type="button" class="da-btn da-header-action-btn" @click="isSlim = !isSlim"
          :title="(isSlim ? 'Expand' : 'Collapse') + ' panel...'">
          {{ isSlim ? '&#9660;' : '&#9650;' }}
        </button>
      </div>

      <div v-if="store.aiEnabled && aiOpen" class="da-header-ai-row">
        <span class="da-header-ai-lbl">AI:</span>
        <input ref="aiInput" type="text" class="da-header-ai-inp" v-model="aiPrompt"
          placeholder="Describe query in plain English..."
          spellcheck="true" maxlength="500"
          :disabled="store.isLoading"
          @keyup.enter="generateAi" @keyup.escape="closeAi" />
        <button type="button" class="da-btn da-header-ai-submit"
          :disabled="store.isLoading || !aiPrompt.trim()"
          @click="generateAi">Generate</button>
        <button type="button" class="da-btn da-header-ai-close" title="Close AI helper"
          @click="closeAi">&#10005;</button>
      </div>

      <div v-if="queryStr || sortStr" class="da-header-query" @click="copyQuery" title="Click to copy MQL">
        <template v-if="queryStr">
          <div class="da-header-query-lbl">query:</div>
          <div class="da-header-query-val">{{ queryStr }}</div>
        </template>
        <template v-if="sortStr">
          <div class="da-header-sort-preview-lbl">sort:</div>
          <div class="da-header-sort-preview-val">{{ sortStr }}</div>
        </template>
      </div>
    </div>
  </div>
</template>

<script>
app.component("da-header", {
  template: "#da-header",
  data: () => ({
    store: window.daStore,
    sortNull: { key: "__none__", dir: "1" },
    selectNull: { key: "__all__", op: "eq", val: "" },
    selectNoVal: ["exst", "nxst"],
    headers: [],
    select: [{ key: "__all__", op: "eq", val: "" }],
    sort: [{ key: "__none__", dir: "1" }],
    isSlim: true,
    aiOpen: false,
    aiPrompt: "",
    queryStr: undefined,
    sortStr: undefined,
    findOperators: [
      [">", "gt"],
      [">=", "gte"],
      ["=", "eq"],
      ["!=", "ne"],
      ["<=", "lte"],
      ["<", "lt"],
      ["starts", "stw"],
      ["contains", "ctn"],
      ["excludes", "excl"],
      ["ends", "endw"],
      ["exists", "exst"],
      ["! exists", "nxst"]
    ],
    sortOperators: [
      ["asc", "1"],
      ["desc", "-1"]
    ]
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
      this.headers = newData.headers ? [...newData.headers].sort() : [];
      const params = this.store.getQueryParameters(newData.table);
      const hasSort = params && Array.isArray(params.sort) && params.sort.length > 0;
      this.sort = hasSort
        ? params.sort.map(s => ({ key: s.key, dir: String(s.dir) }))
        : this.resetSort();
      const hasSelect = params && Array.isArray(params.select) && params.select.length > 0;
      this.select = hasSelect
        ? params.select.map(s => ({ key: s.key, op: s.op, val: s.val }))
        : this.resetSelect();
      this.generateQuery();
      this.isSlim = this.select.length <= 1 && this.sort.length <= 1;
    }
  },
  methods: {
    resetSelect() {
      this.queryStr = undefined;
      return [{ ...this.selectNull }];
    },
    resetSort() {
      this.sortStr = undefined;
      return [{ ...this.sortNull }];
    },
    onChangeSelect(idx, val, evt) {
      if (evt && evt.key === "Enter") {
        return;
      }
      this.store.log(`change: ${val} - ${JSON.stringify(this.select[idx])}`);
      this.generateQuery();
    },
    onChangeSort(idx, val) {
      this.store.log(`sort: ${val} - ${JSON.stringify(this.sort[idx])}`);
      this.generateQuery();
    },
    generateQuery() {
      const selectData = [];
      for (let i = 0; i < this.select.length; i++) {
        const sel = this.select[i];
        if (this.selectNull.key === sel.key) {
          continue;
        }
        switch (sel.op) {
          case "eq":
          case "gt":
          case "gte":
          case "lt":
          case "lte":
          case "ne":
            if (sel.val != null && sel.val !== "") {
              const type = this.store.getColumnType(sel.key);
              const val = type === "string" ? `'${sel.val}'` : sel.val;
              selectData.push(`{${sel.key}: {$${sel.op}: ${val}}}`);
            }
            break;
          case "exst":
          case "nxst":
            selectData.push(`{${sel.key}: {$exists: ${sel.op === "exst"}}}`);
            break;
          case "ctn":
            selectData.push(`{${sel.key}: {$regex: /.*${sel.val || ""}.*/i}}`);
            break;
          case "excl":
            selectData.push(`{${sel.key}: {$regex: /^(?!.*${sel.val || ""}).*/i}}`);
            break;
          case "endw":
            selectData.push(`{${sel.key}: {$regex: /${sel.val || ""}$/i}}`);
            break;
          case "stw":
            selectData.push(`{${sel.key}: {$regex: /^${sel.val || ""}/i}}`);
            break;
        }
      }
      this.queryStr = selectData.length === 0
        ? undefined
        : selectData.length === 1
          ? selectData[0]
          : `{$and: [${selectData.join(",")}]}`;

      const sortData = [];
      for (let i = 0; i < this.sort.length; i++) {
        const srt = this.sort[i];
        if (this.sortNull.key === srt.key) {
          continue;
        }
        sortData.push(`${srt.key}: ${srt.dir}`);
      }
      this.sortStr = sortData.length === 0 ? undefined : `{${sortData.join(",")}}`;
    },
    addSelect(idx) {
      if (idx === 0) {
        if (this.selectNull.key !== this.select[this.select.length - 1].key) {
          this.select.push({ ...this.selectNull });
        }
      } else {
        this.select.splice(idx, 1);
      }
      this.generateQuery();
      this.isSlim = this.select.length === 1 && this.sort.length === 1;
    },
    addSort(idx) {
      if (idx === 0) {
        if (this.sortNull.key !== this.sort[this.sort.length - 1].key) {
          this.sort.push({ ...this.sortNull });
        }
      } else {
        this.sort.splice(idx, 1);
      }
      this.generateQuery();
      this.isSlim = this.select.length === 1 && this.sort.length === 1;
    },
    copyQuery() {
      if (!this.data) {
        return undefined;
      }
      this.generateQuery();
      let str = `db.getCollection('${this.data.table}').find(${this.queryStr ? this.queryStr : "{}"})`;
      if (this.sortStr) {
        str = `${str}.sort(${this.sortStr})`;
      }
      this.store.copyText(str, "Query copied");
      return str;
    },
    submit() {
      if (!this.data) {
        return;
      }
      const params = this.store.getQueryParameters(this.data.table);
      params.select = undefined;
      const isSelect = this.select.length > 0 && this.selectNull.key !== this.select[0].key;
      if (isSelect) {
        const select = [];
        for (const sel of this.select) {
          if (this.selectNull.key !== sel.key) {
            const copy = { key: sel.key, op: sel.op, val: sel.val };
            const type = this.store.getColumnType(copy.key);
            if (copy.val != null && copy.val !== "" && type && ["double", "int", "long"].includes(type)) {
              const num = Number(copy.val);
              if (!Number.isNaN(num)) {
                copy.val = num;
              }
            } else if (type === "bool" && (copy.val === "true" || copy.val === "false")) {
              copy.val = copy.val === "true";
            }
            select.push(copy);
          }
        }
        if (select.length > 0) {
          params.select = select;
        }
      }

      params.sort = undefined;
      const isSort = this.sort.length > 0 && this.sortNull.key !== this.sort[0].key;
      if (isSort) {
        const sort = [];
        for (const srt of this.sort) {
          if (this.sortNull.key !== srt.key) {
            sort.push({ key: srt.key, dir: String(srt.dir) });
          }
        }
        if (sort.length > 0) {
          params.sort = sort;
        }
      }

      params.page = 1;
      this.store.getTableData(this.data.db, this.data.table, params);
    },
    toggleAi() {
      this.aiOpen = !this.aiOpen;
      if (this.aiOpen) {
        this.$nextTick(() => {
          if (this.$refs.aiInput) {
            this.$refs.aiInput.focus();
          }
        });
      }
    },
    closeAi() {
      this.aiOpen = false;
    },
    async generateAi() {
      if (!this.data || !this.data.table || this.store.isLoading) {
        return;
      }
      const prompt = (this.aiPrompt || "").trim();
      if (!prompt) {
        return;
      }
      const res = await this.store.generateAiQuery(this.data.db, this.data.table, prompt);
      if (!res) {
        return;
      }
      const hasSelect = Array.isArray(res.select) && res.select.length > 0;
      this.select = hasSelect
        ? res.select.map(s => ({
            key: s.key,
            op: s.op,
            val: s.val != null ? String(s.val) : ""
          }))
        : this.resetSelect();
      const hasSort = Array.isArray(res.sort) && res.sort.length > 0;
      this.sort = hasSort
        ? res.sort.map(s => ({ key: s.key, dir: String(s.dir) }))
        : this.resetSort();
      this.generateQuery();
      this.isSlim = this.select.length <= 1 && this.sort.length <= 1 && !this.queryStr && !this.sortStr;
      this.store.publishMessage(res.explanation || "AI query generated; review and execute", "default");
    }
  }
});
</script>

<style>
.da-header-slim {
  min-height: var(--da-header-height);
  height: var(--da-header-height);
}

.da-header-tall {
  height: auto;
}

.da-header-content {
  width: 100%;
  overflow: hidden;
  padding: 0 10pt;
}

.da-header-selection {
  width: 100%;
  display: grid;
  grid-template-columns: auto auto auto auto auto auto auto auto auto auto auto auto auto auto 20pt 20pt auto 1fr 40pt;
  column-gap: 5pt;
  row-gap: 3pt;
  padding: 4pt 0;
  line-height: 18pt;
  align-items: center;
}

.da-header-selection input,
.da-header-selection select {
  font-family: "Roboto Condensed", sans-serif;
}

.da-header-filler {
  grid-row: 1;
  width: 10pt;
  text-align: center;
  color: var(--da-border);
}

.da-header-filler-1 {
  grid-column: 3;
}

.da-header-filler-2 {
  grid-column: 9;
}

.da-header-filler-3 {
  grid-column: 14;
}

.da-header-table-lbl {
  grid-column: 1;
}

.da-header-table-val {
  grid-column: 2;
  font-weight: bold;
  max-width: 140pt;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.da-header-find-lbl {
  grid-row: 1;
  grid-column: 4;
}

.da-header-find-key {
  grid-column: 5;
  width: 100pt;
}

.da-header-find-key select {
  width: 100%;
  max-width: 100pt;
}

.da-header-find-op {
  grid-column: 6;
}

.da-header-find-op select {
  max-width: 60pt;
}

.da-header-find-val {
  grid-column: 7;
}

.da-header-find-val input {
  max-width: 75pt;
}

.da-header-select-btn {
  grid-column: 8;
  display: flex;
  align-items: center;
  justify-content: center;
}

.da-header-sort-lbl {
  grid-row: 1;
  grid-column: 10;
}

.da-header-sort-key {
  grid-column: 11;
  width: 100pt;
}

.da-header-sort-key select {
  width: 100%;
  max-width: 100pt;
}

.da-header-sort-op {
  grid-column: 12;
}

.da-header-sort-op select {
  max-width: 55pt;
}

.da-header-sort-btn {
  grid-column: 13;
  display: flex;
  align-items: center;
  justify-content: center;
}

.da-header-copy-btn {
  grid-column: 15;
  grid-row: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

.da-header-submit-btn {
  grid-column: 16;
  grid-row: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

.da-header-ai-btn {
  grid-column: 17;
  grid-row: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

.da-header-ai-toggle {
  width: 22pt;
  font-size: 9pt;
  font-weight: bold;
}

.da-header-ai-active {
  border-color: var(--da-highlight-strong);
  background-color: var(--da-highlight);
}

.da-header-ai-row {
  grid-column: 1 / -1;
  display: flex;
  align-items: center;
  gap: 6pt;
  padding: 2pt 0;
  border-top: 1px solid var(--da-border);
}

.da-header-ai-lbl {
  font-weight: bold;
  flex: 0 0 auto;
}

.da-header-ai-inp {
  flex: 1 1 auto;
  min-width: 140pt;
  padding: 1pt 5pt;
  border: 1pt solid var(--da-border);
  border-radius: 3pt;
}

.da-header-ai-submit {
  padding: 1pt 8pt;
  height: 18pt;
  font-size: 10pt;
  flex: 0 0 auto;
}

.da-header-ai-close {
  width: 18pt;
  height: 18pt;
  font-size: 10pt;
  flex: 0 0 auto;
}

.da-header-panel-btn {
  grid-row: 1;
  grid-column: -1;
  display: flex;
  align-items: center;
  justify-content: center;
}

.da-header-mini-btn {
  width: 14pt;
  height: 14pt;
  border-radius: 6pt;
  border-color: transparent;
  font-size: 10pt;
}

.da-header-action-btn {
  width: 16pt;
  height: 16pt;
  font-size: 11pt;
}

.da-header-query {
  grid-column: 1 / -1;
  display: grid;
  grid-template-columns: 40pt auto 40pt auto 1fr;
  column-gap: 10pt;
  border-top: 1px solid var(--da-border);
  cursor: pointer;
}

.da-header-query:active .da-header-query-val,
.da-header-query:active .da-header-sort-preview-val {
  color: var(--da-error);
}
</style>
