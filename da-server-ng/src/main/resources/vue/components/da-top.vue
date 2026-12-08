<template id="da-top">
  <div class="da-top-content" :class="store.isTopVisible ? 'da-top-open' : 'da-top-closed'">
    <div class="da-top-wrapper">
      <div class="da-top-label">Connect:</div>
      <div class="da-top-value">
        <input aria-label="Connection string" class="da-top-input" type="password" size="64"
          spellcheck="false" autocomplete="off" autocapitalize="off" autocorrect="off"
          v-model="cStr" @keyup.enter="submit" placeholder="mongodb://..." />
      </div>
      <div class="da-top-submit">
        <button type="button" class="da-btn da-top-button" @click="submit" title="Connect...">Connect</button>
      </div>
    </div>
  </div>
</template>

<script>
app.component("da-top", {
  template: "#da-top",
  data: () => ({
    store: window.daStore,
    cStr: ""
  }),
  methods: {
    async submit() {
      if (!this.cStr || this.cStr.trim().length === 0) {
        this.store.log("Missing Connection string");
        return;
      }
      this.store.isTopVisible = false;
      const db = await this.store.connect(this.cStr);
      if (db) {
        this.cStr = "";
      }
    }
  }
});
</script>

<style>
.da-top-content {
  width: 100%;
  overflow: hidden;
}

.da-top-open {
  height: fit-content;
  padding: 2pt;
  border-bottom: 1pt solid var(--da-border);
  visibility: visible;
}

.da-top-closed {
  height: 0;
  padding: 0;
  border-bottom: 0;
  visibility: hidden;
}

.da-top-wrapper {
  margin-left: auto;
  margin-right: auto;
  width: fit-content;
  display: grid;
  grid-template-columns: 50pt auto 54pt;
  align-items: center;
}

.da-top-label {
  grid-column: 1;
  padding-top: 1pt;
}

.da-top-value {
  grid-column: 2;
}

.da-top-input {
  max-width: 100%;
}

.da-top-submit {
  grid-column: 3;
  padding: 0 2pt;
  display: flex;
  align-items: center;
  justify-content: center;
}

.da-top-button {
  width: 50pt;
  height: 16pt;
  font-size: 11pt;
}
</style>
