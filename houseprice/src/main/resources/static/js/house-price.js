(() => {
  const state = { rows: [], filtered: [] };
  const first = (obj, keys, fallback = "") => {
    for (const key of keys) if (obj && obj[key] !== undefined && obj[key] !== null && obj[key] !== "") return obj[key];
    return fallback;
  };
  const dateText = value => {
    if (!value) return "—";
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? String(value) : date.toLocaleString("zh-CN", { year:"numeric", month:"2-digit", day:"2-digit" });
  };
  const priceText = value => {
    if (value === "" || value === null || value === undefined) return "—";
    const number = Number(value);
    return Number.isFinite(number) ? `${number.toLocaleString("zh-CN")} 元/㎡` : String(value);
  };
  function normalize(data) {
    if (Array.isArray(data)) return data;
    if (data && Array.isArray(data.data)) return data.data;
    if (data && Array.isArray(data.content)) return data.content;
    if (data && Array.isArray(data.records)) return data.records;
    return [];
  }
  function render() {
    const tbody = document.getElementById("priceRows");
    const count = document.getElementById("resultCount");
    const keyword = (document.getElementById("keyword").value || "").trim().toLowerCase();
    state.filtered = state.rows.filter(row => {
      const text = [row.city,row.province,row.district,row.area,row.community,row.communityName,row.name,row.address]
        .filter(v => v !== undefined && v !== null).join(" ").toLowerCase();
      return text.includes(keyword);
    });
    count.textContent = `共 ${state.filtered.length} 条记录`;
    tbody.replaceChildren();
    if (!state.filtered.length) {
      const tr = document.createElement("tr"), td = document.createElement("td");
      td.colSpan = 5; td.className = "empty-cell";
      td.textContent = state.rows.length ? "没有找到匹配的记录" : "接口暂未返回数据";
      tr.append(td); tbody.append(tr); return;
    }
    for (const row of state.filtered) {
      const tr = document.createElement("tr");
      const values = [
        first(row, ["city","cityName"], "重庆市"),
        first(row, ["district","area","districtName"], "巴南区"),
        first(row, ["community","communityName","name","address"], "—"),
        priceText(first(row, ["averagePrice","avgPrice","price","unitPrice","pricePerSquareMeter"], "")),
        dateText(first(row, ["collectedAt","updatedAt","createdAt","date","updateTime"], ""))
      ];
      values.forEach((value, index) => {
        const td = document.createElement("td");
        td.textContent = value;
        if (index === 3) td.className = "price-cell";
        tr.append(td);
      });
      tbody.append(tr);
    }
  }
  async function load() {
    const tbody = document.getElementById("priceRows");
    const count = document.getElementById("resultCount");
    const message = document.getElementById("tableMessage");
    document.getElementById("refreshButton").disabled = true;
    count.textContent = "正在加载数据…";
    tbody.innerHTML = '<tr><td colspan="5" class="empty-cell">正在加载，请稍候…</td></tr>';
    message.classList.add("hidden");
    try {
      const response = await fetch("/api/house-prices", { credentials: "same-origin" });
      if (response.status === 401) {
        window.location.replace("/cloud/house-price/login.html");
        return;
      }
      if (!response.ok) throw new Error(`接口请求失败（HTTP ${response.status}）`);
      const data = await response.json();
      state.rows = normalize(data);
      render();
      if (!state.rows.length) {
        message.textContent = "接口请求成功，但返回的数据结构中没有识别到记录数组。请检查 /api/house-prices 的实际返回格式。";
        message.classList.remove("hidden");
      }
    } catch (error) {
      state.rows = [];
      render();
      message.textContent = `${error.message}。请确认 Spring Boot 已启动，并检查后端接口。`;
      message.classList.remove("hidden");
    } finally {
      document.getElementById("refreshButton").disabled = false;
    }
  }
  function init() {
    document.getElementById("filterForm").addEventListener("submit", event => { event.preventDefault(); render(); });
    document.getElementById("keyword").addEventListener("input", render);
    document.getElementById("clearButton").addEventListener("click", () => { document.getElementById("keyword").value = ""; render(); });
    document.getElementById("refreshButton").addEventListener("click", load);
    load();
  }
  window.HousePricePage = { init, load };
})();