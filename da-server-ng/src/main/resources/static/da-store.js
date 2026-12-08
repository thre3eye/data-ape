(function () {
  function readInitialTheme() {
    try {
      return localStorage.getItem('data-ape-theme') === 'light' ? 'light' : 'dark';
    } catch (e) {
      console.warn('Unable to read the saved theme preference.', e);
      return 'dark';
    }
  }

  function applyThemeToDom(theme) {
    if (theme === 'light') {
      document.documentElement.dataset.theme = 'light';
    } else {
      document.documentElement.dataset.theme = 'dark';
    }
  }

  const initialTheme = readInitialTheme();
  applyThemeToDom(initialTheme);

  const store = Vue.reactive({
    theme: initialTheme,
    isTopVisible: true,
    db: null,
    writeToken: null,
    aiEnabled: false,
    decimalDigits: 2,
    _decimalsCustomized: false,
    _loadingCount: 0,
    disconnecting: false,

    data: null,
    displayMap: {},
    queryMap: {},
    highlight: null,

    selection: null,
    selectionText: '',
    originalDocument: null,

    configNotice: null,
    message: { text: '', level: 'default' },
    _msgTimer: null,

    get isLoading() {
      return this._loadingCount > 0;
    },

    get canWrite() {
      return !!this.writeToken;
    },

    get dbName() {
      return this.db ? this.db.dbName : '';
    },

    get tables() {
      return this.db && Array.isArray(this.db.tables) ? this.db.tables : [];
    },

    log(msg) {
      if (typeof console !== 'undefined' && console.debug) {
        console.debug(new Date().toISOString(), msg);
      }
    },

    beginLoading() {
      this._loadingCount += 1;
    },

    endLoading() {
      this._loadingCount = Math.max(0, this._loadingCount - 1);
    },

    publishMessage(text, level = 'default') {
      if (this._msgTimer) {
        clearTimeout(this._msgTimer);
        this._msgTimer = null;
      }
      this.message = { text: text || '', level: level || 'default' };
      if (text) {
        this._msgTimer = setTimeout(() => {
          this.message = { text: '', level: 'default' };
          this._msgTimer = null;
        }, 5000);
      }
    },

    dismissConfigNotice() {
      this.configNotice = null;
    },

    async copyText(text, successMsg = 'Copied to clipboard') {
      try {
        if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
          await navigator.clipboard.writeText(text);
        } else {
          const ta = document.createElement('textarea');
          ta.value = text;
          ta.setAttribute('readonly', '');
          ta.style.position = 'fixed';
          ta.style.opacity = '0';
          document.body.appendChild(ta);
          ta.select();
          const ok = document.execCommand('copy');
          document.body.removeChild(ta);
          if (!ok) {
            throw new Error('Clipboard copy command was rejected');
          }
        }
        this.publishMessage(successMsg, 'default');
        this.log(successMsg);
        return true;
      } catch (err) {
        const msg = `Err copying to clipboard: ${err}`;
        this.publishMessage(msg, 'error');
        this.log(msg);
        return false;
      }
    },

    setTheme(theme) {
      if (theme !== 'dark' && theme !== 'light') {
        throw new Error('Invalid theme');
      }
      this.theme = theme;
      applyThemeToDom(theme);
      try {
        localStorage.setItem('data-ape-theme', theme);
      } catch (e) {
        console.warn('Unable to save the theme preference.', e);
        alert('Theme changed, but could not be saved for your next visit.');
      }
    },

    setDecimalDigits(val) {
      const parsed = Number(val);
      if (!Number.isFinite(parsed) || parsed < 0) {
        return;
      }
      this.decimalDigits = Math.floor(parsed);
      this._decimalsCustomized = true;
    },

    isDocumentId(value) {
      if (typeof value === 'string') {
        return value.trim().length > 0;
      }
      if (value === null || typeof value !== 'object' || Object.keys(value).length !== 1 || !('$oid' in value)) {
        return false;
      }
      return typeof value.$oid === 'string' && /^[0-9a-f]{24}$/i.test(value.$oid);
    },

    documentIdPath(id) {
      return typeof id === 'string'
        ? encodeURIComponent(id)
        : encodeURIComponent(id.$oid) + '?idType=objectId';
    },

    async requestJson(url, options = {}, defaultErrorMsg = 'Request failed') {
      const resp = await fetch(url, {
        credentials: 'same-origin',
        ...options
      });
      let payload = null;
      const text = await resp.text();
      if (text) {
        try {
          payload = JSON.parse(text);
        } catch (e) {
          payload = null;
        }
      }
      if (!resp.ok) {
        const msg = (payload && typeof payload.msg === 'string' && payload.msg)
          ? payload.msg
          : defaultErrorMsg;
        if (payload && payload.id === -1) {
          this.isTopVisible = true;
        }
        this.publishMessage(msg, 'error');
        const err = new Error(msg);
        err.status = resp.status;
        err.payload = payload;
        throw err;
      }
      return payload;
    },

    getQueryParameters(tableName) {
      if (!this.queryMap[tableName]) {
        this.queryMap[tableName] = {
          page: 1,
          pageSize: 50,
          select: undefined,
          sort: undefined,
          highlight: undefined
        };
      }
      return this.queryMap[tableName];
    },

    initializeConfig(dbName, cfg) {
      if (!cfg || !Array.isArray(cfg.database)) {
        return false;
      }
      const dbCfg = cfg.database.find(d => d && d.id === dbName);
      if (!dbCfg || !Array.isArray(dbCfg.tables)) {
        return false;
      }
      for (const tbl of dbCfg.tables) {
        if (!tbl || !tbl.id || !Array.isArray(tbl.configs)) {
          continue;
        }
        for (const tblCfg of tbl.configs) {
          if (tblCfg && tblCfg.id === 'default') {
            const params = this.getQueryParameters(tbl.id);
            if (Array.isArray(tblCfg.columns) && tblCfg.columns.length > 0) {
              this.displayMap[tbl.id] = [...tblCfg.columns];
            } else {
              delete this.displayMap[tbl.id];
            }
            if (Array.isArray(tblCfg.sort) && tblCfg.sort.length > 0) {
              params.sort = tblCfg.sort.map(s => ({ key: s.col, dir: String(s.dir) }));
            } else {
              params.sort = undefined;
            }
          }
        }
      }
      return true;
    },

    async loadConfig(dbName, options = {}) {
      this.configNotice = null;
      if (!dbName) {
        return null;
      }
      const primaryUrl = `/config/da-config.${encodeURIComponent(dbName)}.json`;
      const fallbackUrl = '/config/da-config.json';
      try {
        let resp = await fetch(primaryUrl, { credentials: 'same-origin' });
        if (resp.status === 404) {
          resp = await fetch(fallbackUrl, { credentials: 'same-origin' });
        }
        if (resp.status === 404) {
          this.configNotice = `No preset config found for "${dbName}" (/config/da-config.${dbName}.json or /config/da-config.json); using default columns and sort.`;
          return null;
        }
        if (!resp.ok) {
          this.publishMessage(`Error getting Config '${dbName}'`, 'error');
          return null;
        }
        const cfg = await resp.json();
        const applied = this.initializeConfig(dbName, cfg);
        if (!applied) {
          this.configNotice = `No preset config found for "${dbName}" (/config/da-config.${dbName}.json or /config/da-config.json); using default columns and sort.`;
          return null;
        }
        if (!options.quiet) {
          this.publishMessage(`Config loaded '${dbName}'`, 'default');
        }
        return cfg;
      } catch (e) {
        this.log(e);
        this.publishMessage(`Error getting Config '${dbName}'`, 'error');
        return null;
      }
    },

    async connect(cstr) {
      this.beginLoading();
      this.writeToken = null;
      this.configNotice = null;
      try {
        const resp = await this.requestJson('/connect', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ cstr })
        }, 'Error Connecting');

        this.writeToken = resp.writeToken || null;
        this.aiEnabled = !!resp.aiEnabled;
        this.db = {
          dbName: resp.dbName,
          tables: resp.tables || [],
          decimaldigits: resp.decimaldigits
        };
        this.displayMap = {};
        this.queryMap = {};
        this.data = null;
        this.highlight = null;
        this.selection = null;
        this.selectionText = '';
        this.originalDocument = null;
        if (typeof resp.decimaldigits === 'number' && !this._decimalsCustomized) {
          this.decimalDigits = resp.decimaldigits;
        }
        this.isTopVisible = false;
        this.updateBrowserUrl();

        await this.loadConfig(resp.dbName, { quiet: true });
        this.publishMessage(`Connected '${resp.dbName}'`, 'default');
        return this.db;
      } catch (e) {
        this.log(e);
        this.db = null;
        this.writeToken = null;
        this.aiEnabled = false;
        this.isTopVisible = true;
        return null;
      } finally {
        this.endLoading();
      }
    },

    async disconnect() {
      const payload = await this.requestJson('/disconnect', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'X-Data-Ape-Disconnect': '1'
        },
        body: '{}'
      }, 'Could not disconnect database. Try again.');
      if (!payload || !payload.result) {
        throw new Error('Database disconnect was not confirmed');
      }
      this.writeToken = null;
      this.aiEnabled = false;
      this.db = null;
      this.data = null;
      this.displayMap = {};
      this.queryMap = {};
      this.highlight = null;
      this.selection = null;
      this.selectionText = '';
      this.originalDocument = null;
      this.configNotice = null;
      return true;
    },

    async getTables(dbName) {
      if (!dbName) {
        this.publishMessage('DB not connected', 'error');
        this.isTopVisible = true;
        return null;
      }
      this.beginLoading();
      try {
        const resp = await this.requestJson(
          `/tables/${encodeURIComponent(dbName)}`,
          {},
          'Error getting Tables'
        );
        this.aiEnabled = !!resp.aiEnabled;
        this.db = {
          dbName: resp.dbName,
          tables: resp.tables || [],
          decimaldigits: resp.decimaldigits
        };
        if (typeof resp.decimaldigits === 'number' && !this._decimalsCustomized) {
          this.decimalDigits = resp.decimaldigits;
        }
        this.publishMessage('Tables loaded', 'default');
        return this.db;
      } catch (e) {
        this.log(e);
        return null;
      } finally {
        this.endLoading();
      }
    },

    async getTableData(dbName, tableName, queryParams) {
      this.beginLoading();
      try {
        const sp = new URLSearchParams();
        if (queryParams) {
          sp.set('page', String(queryParams.page || 1));
          sp.set('page_size', String(queryParams.pageSize || 50));
          if (Array.isArray(queryParams.sort) && queryParams.sort.length > 0) {
            sp.set('sort', JSON.stringify(queryParams.sort.map(s => ({
              key: s.key,
              dir: String(s.dir)
            }))));
          }
          if (Array.isArray(queryParams.select) && queryParams.select.length > 0) {
            sp.set('select', JSON.stringify(queryParams.select.map(s => (
              s.val != null && s.val !== ''
                ? { key: s.key, op: s.op, val: s.val }
                : { key: s.key, op: s.op }
            ))));
          }
        }
        sp.set('count_total', 'true');

        const url = `/data/${encodeURIComponent(dbName)}/${encodeURIComponent(tableName)}?${sp.toString()}`;
        const payload = await this.requestJson(url, {}, 'Error getting Data');
        const raw = payload && payload.data ? payload.data : null;
        if (!raw) {
          return null;
        }
        const headers = raw.fieldMap ? Object.keys(raw.fieldMap) : [];
        const savedCols = this.displayMap[raw.table];
        const activeColumns = (Array.isArray(savedCols) && savedCols.length > 0) ? [...savedCols] : null;

        const normalizedSort = Array.isArray(raw.sort)
          ? raw.sort.map(s => ({ key: s.key, dir: String(s.dir) }))
          : undefined;

        this.data = {
          db: raw.db,
          table: raw.table,
          fieldMap: raw.fieldMap || {},
          headers,
          data: raw.data || [],
          dataSize: Number(raw.dataSize || 0),
          querySize: Number(raw.querySize != null ? raw.querySize : -1),
          page: Number(raw.page || 1),
          pageSize: Number(raw.pageSize || 50),
          select: raw.select,
          sort: normalizedSort,
          query: raw.query,
          activeColumns
        };

        this.queryMap[tableName] = {
          page: this.data.page,
          pageSize: this.data.pageSize,
          select: this.data.select ? this.data.select.map(s => ({ ...s })) : undefined,
          sort: this.data.sort ? this.data.sort.map(s => ({ ...s })) : undefined,
          highlight: queryParams ? queryParams.highlight : undefined
        };
        this.highlight = this.queryMap[tableName].highlight || null;

        if (this.selection && this.selection.table !== raw.table) {
          this.selection = null;
          this.selectionText = '';
          this.originalDocument = null;
        }

        this.updateBrowserUrl();
        return this.data;
      } catch (e) {
        this.log(e);
        return null;
      } finally {
        this.endLoading();
      }
    },

    async generateAiQuery(dbName, tableName, prompt) {
      this.beginLoading();
      try {
        return await this.requestJson(
          `/ai/query/${encodeURIComponent(dbName)}/${encodeURIComponent(tableName)}`,
          {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ prompt })
          },
          'Error generating AI query'
        );
      } catch (e) {
        this.log(e);
        return null;
      } finally {
        this.endLoading();
      }
    },

    async getDocument(dbName, tableName, id) {
      try {
        const url = `/document/${encodeURIComponent(dbName)}/${encodeURIComponent(tableName)}/${this.documentIdPath(id)}`;
        const payload = await this.requestJson(url, {}, 'Error loading document');
        return payload ? payload.document : null;
      } catch (e) {
        this.log(e);
        return null;
      }
    },

    async saveRecord(dbName, tableName, original, replacement) {
      if (!this.writeToken) {
        this.publishMessage('Write capability is not available', 'error');
        return false;
      }
      try {
        const url = `/save/${encodeURIComponent(dbName)}/${encodeURIComponent(tableName)}`;
        const payload = await this.requestJson(url, {
          method: 'PUT',
          headers: {
            'Content-Type': 'application/json',
            'X-Data-Ape-CSRF': this.writeToken
          },
          body: JSON.stringify({ original, replacement })
        }, 'Error saving document');
        return !!(payload && payload.result);
      } catch (e) {
        this.log(e);
        return false;
      }
    },

    async deleteRecord(dbName, tableName, id) {
      if (!this.writeToken) {
        throw new Error('Write capability is not available');
      }
      const url = `/delete/${encodeURIComponent(dbName)}/${encodeURIComponent(tableName)}/${this.documentIdPath(id)}`;
      const payload = await this.requestJson(url, {
        method: 'DELETE',
        headers: {
          'X-Data-Ape-CSRF': this.writeToken
        }
      }, 'Error deleting document');
      return !!(payload && payload.result);
    },

    getActiveHeaders() {
      if (!this.data) {
        return [];
      }
      const headers = this.data.headers || [];
      const active = this.data.activeColumns;
      if (Array.isArray(active) && active.length > 0) {
        const valid = active.filter(c => headers.indexOf(c) >= 0);
        if (valid.length > 0) {
          return valid;
        }
      }
      return headers;
    },

    getHiddenColumns() {
      if (!this.data) {
        return [];
      }
      const headers = this.data.headers || [];
      const active = this.data.activeColumns;
      if (Array.isArray(active) && active.length > 0) {
        return headers.filter(c => active.indexOf(c) < 0);
      }
      return [];
    },

    getColumnData(header) {
      if (!this.data || !this.data.headers) {
        return [];
      }
      const idx = this.data.headers.indexOf(header);
      if (idx < 0 || !this.data.data || !this.data.data[idx]) {
        return [];
      }
      return this.data.data[idx];
    },

    getColumnType(header) {
      if (!this.data || !this.data.fieldMap || !header) {
        return undefined;
      }
      return this.data.fieldMap[header];
    },

    formatCell(value, field) {
      if (value == null) {
        return '';
      }
      if (field === '_id' && this.isDocumentId(value) && typeof value !== 'string') {
        return `ObjectId(${value.$oid})`;
      }
      const type = this.getColumnType(field);
      if (type === 'double' && value !== '' && typeof value !== 'boolean' && !isNaN(Number(value))) {
        return Number(value).toFixed(this.decimalDigits);
      }
      if (typeof value === 'object') {
        return JSON.stringify(value);
      }
      return value;
    },

    swapColumns(srcKey, dstKey) {
      if (!this.data || !srcKey || !dstKey || srcKey === dstKey) {
        return;
      }
      const cols = [...this.getActiveHeaders()];
      const srcIdx = cols.indexOf(srcKey);
      const dstIdx = cols.indexOf(dstKey);
      if (srcIdx < 0 || dstIdx < 0) {
        return;
      }
      const tmp = cols[srcIdx];
      cols[srcIdx] = cols[dstIdx];
      cols[dstIdx] = tmp;
      this.data.activeColumns = cols;
      this.displayMap[this.data.table] = [...cols];
    },

    hideColumn(col) {
      if (!this.data || !col) {
        return;
      }
      const cols = this.getActiveHeaders().filter(c => c !== col);
      if (cols.length === 0) {
        this.publishMessage('Cannot hide the last visible column', 'warn');
        return;
      }
      this.data.activeColumns = cols;
      this.displayMap[this.data.table] = [...cols];
    },

    viewColumn(col) {
      if (!this.data) {
        return;
      }
      let cols = [...this.getActiveHeaders()];
      if (!col) {
        const missing = (this.data.headers || []).filter(c => cols.indexOf(c) < 0);
        cols = [...missing, ...cols];
      } else {
        if (cols.indexOf(col) >= 0 || (this.data.headers || []).indexOf(col) < 0) {
          return;
        }
        cols = [col, ...cols];
      }
      this.data.activeColumns = cols;
      this.displayMap[this.data.table] = [...cols];
    },

    updateBrowserUrl() {
      if (!this.data || !this.data.table) {
        history.replaceState(null, '', '/');
        return;
      }
      const params = this.queryMap[this.data.table];
      if (!params) {
        history.replaceState(null, '', '/');
        return;
      }
      const sp = new URLSearchParams();
      sp.set('db', this.data.db);
      sp.set('table', this.data.table);
      sp.set('page', String(params.page || 1));
      sp.set('pageSize', String(params.pageSize || 50));
      if (Array.isArray(params.select) && params.select.length > 0) {
        sp.set('select', JSON.stringify(params.select));
      }
      if (Array.isArray(params.sort) && params.sort.length > 0) {
        sp.set('sort', JSON.stringify(params.sort));
      }
      if (params.highlight) {
        sp.set('highlight', params.highlight);
      }
      history.replaceState(null, '', '/?' + sp.toString());
    },

    async processWebQueryFromLocation() {
      const sp = new URLSearchParams(window.location.search);
      const db = sp.get('db');
      const table = sp.get('table');
      if (!db || !table) {
        return;
      }
      this.log(`web query db=${db} table=${table}`);
      await this.loadConfig(db, { quiet: true });

      const params = this.getQueryParameters(table);
      const pageVal = Number(sp.get('page'));
      if (Number.isFinite(pageVal) && pageVal >= 1) {
        params.page = Math.floor(pageVal);
      }
      const pageSizeVal = Number(sp.get('pageSize'));
      if (Number.isFinite(pageSizeVal) && pageSizeVal >= 1) {
        params.pageSize = Math.floor(pageSizeVal);
      }
      const sortStr = sp.get('sort');
      if (sortStr && sortStr.indexOf(':') >= 0) {
        try {
          const parsed = JSON.parse(sortStr);
          if (Array.isArray(parsed)) {
            params.sort = parsed.map(s => ({ key: s.key, dir: String(s.dir) }));
          }
        } catch (e) {
          this.log(e);
        }
      }
      const selectStr = sp.get('select');
      if (selectStr && selectStr.indexOf(':') >= 0) {
        try {
          const parsed = JSON.parse(selectStr);
          if (Array.isArray(parsed)) {
            params.select = parsed;
          }
        } catch (e) {
          this.log(e);
        }
      }
      const highlight = sp.get('highlight');
      if (highlight) {
        params.highlight = highlight;
      }

      this.isTopVisible = false;
      const dbDesc = await this.getTables(db);
      if (!dbDesc) {
        return;
      }
      await this.getTableData(db, table, params);
    }
  });

  window.daStore = store;
})();
