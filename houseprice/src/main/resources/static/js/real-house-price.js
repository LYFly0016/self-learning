(() => {
  const state = { payload: null };

  const formatIndex = value => {
    if (value === null || value === undefined) return "—";
    const number = Number(value);
    return Number.isFinite(number) ? number.toFixed(1) : String(value);
  };

  const trendClass = value => {
    if (value === null || value === undefined) return "";
    const number = Number(value);
    if (!Number.isFinite(number)) return "";
    if (number > 100) return "index-up";
    if (number < 100) return "index-down";
    return "index-flat";
  };

  const trendArrow = value => {
    if (value === null || value === undefined) return "";
    const number = Number(value);
    if (!Number.isFinite(number)) return "";
    if (number > 100) return "↑";
    if (number < 100) return "↓";
    return "→";
  };

  function indexCell(value) {
    const td = document.createElement("td");
    td.className = `index-cell ${trendClass(value)}`.trim();
    const text = document.createElement("span");
    text.textContent = formatIndex(value);
    td.append(text);
    const arrow = trendArrow(value);
    if (arrow) {
      const mark = document.createElement("span");
      mark.className = "index-arrow";
      mark.textContent = arrow;
      td.append(mark);
    }
    return td;
  }

  function render() {
    const tbody = document.getElementById("priceRows");
    const keyword = document.getElementById("cityKeyword").value.trim();
    const allCities = state.payload?.cities || [];
    const cities = keyword
      ? allCities.filter(city => city.cityName.includes(keyword) || city.cityCode === keyword)
      : allCities;

    document.getElementById("resultCount").textContent = state.payload
      ? `共 ${cities.length} 个城市 · ${state.payload.month || ""}`
      : "暂无数据";

    tbody.replaceChildren();

    if (!cities.length) {
      const tr = document.createElement("tr");
      const td = document.createElement("td");
      td.colSpan = 5;
      td.className = "empty-cell";
      td.textContent = state.payload
        ? "没有找到匹配的城市"
        : "接口暂未返回数据";
      tr.append(td);
      tbody.append(tr);
      return;
    }

    for (const city of cities) {
      const tr = document.createElement("tr");
      const name = document.createElement("td");
      name.textContent = city.cityName;
      tr.append(
        name,
        indexCell(city.newHomeMom),
        indexCell(city.newHomeYoy),
        indexCell(city.secondHandMom),
        indexCell(city.secondHandYoy)
      );
      tbody.append(tr);
    }
  }

  async function request(url) {
    const response = await fetch(url, {
      credentials: "same-origin",
      headers: { Accept: "application/json" }
    });

    if (response.status === 401) {
      window.location.replace("/cloud/house-price/login.html");
      throw new Error("请先登录");
    }

    const body = await response.json().catch(() => null);

    if (!response.ok) {
      throw new Error(body?.message || `请求失败（HTTP ${response.status}）`);
    }

    return body;
  }

  function formatFetchedAt(value) {
    if (!value) return "—";
    const date = new Date(value);
    return Number.isNaN(date.getTime())
      ? String(value)
      : date.toLocaleString("zh-CN", { hour12: false });
  }

  async function load() {
    const button = document.getElementById("refreshButton");
    const message = document.getElementById("tableMessage");

    button.disabled = true;
    message.classList.add("hidden");
    document.getElementById("resultCount").textContent = "正在加载数据…";

    try {
      state.payload = await request("/api/house-prices/real");

      document.getElementById("monthTitle").textContent =
        `${state.payload.month} · 70 个大中城市住宅销售价格指数`;
      document.getElementById("sourceMeta").textContent =
        `数据来源：${state.payload.source} · 抓取时间：${formatFetchedAt(state.payload.fetchedAt)}`;

      render();
    } catch (error) {
      state.payload = null;
      render();
      message.textContent = error.message || "加载失败，请稍后重试";
      message.classList.remove("hidden");
    } finally {
      button.disabled = false;
    }
  }

  function init() {
    document.getElementById("filterForm").addEventListener("submit", event => {
      event.preventDefault();
      render();
    });

    document.getElementById("cityKeyword").addEventListener("input", render);

    document.getElementById("clearButton").addEventListener("click", () => {
      document.getElementById("cityKeyword").value = "";
      render();
    });

    document.getElementById("refreshButton").addEventListener("click", load);

    load();
  }

  window.RealHousePricePage = { init, load };
})();
