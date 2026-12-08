(() => {
  const jsonHeaders = { "Content-Type": "application/json" };
  async function request(url, options = {}) {
    const response = await fetch(url, { credentials: "same-origin", ...options });
    const contentType = response.headers.get("content-type") || "";
    let body = null;
    if (contentType.includes("application/json")) {
      try { body = await response.json(); } catch (_) {}
    } else {
      try { body = await response.text(); } catch (_) {}
    }
    if (!response.ok) {
      const message = body && typeof body === "object"
        ? (body.message || body.error || body.detail)
        : body;
      throw new Error(message || `请求失败（HTTP ${response.status}）`);
    }
    return body;
  }
  function showMessage(form, message, type = "error") {
    const box = form.querySelector("#formMessage");
    if (!box) return;
    box.textContent = message;
    box.className = `form-message ${type}`;
  }
  function setLoading(form, loading, label) {
    const button = form.querySelector("#submitButton");
    if (!button) return;
    button.disabled = loading;
    button.style.opacity = loading ? ".65" : "1";
    button.innerHTML = loading ? "处理中…" : label;
  }
  async function refreshHeader() {
    const loginLink = document.getElementById("loginLink");
    const registerLink = document.getElementById("registerLink");
    const userArea = document.getElementById("userArea");
    if (!userArea) return;
    try {
      const user = await request("/api/auth/me");
      const actual = user && (user.user || user.data || user);
      const name = actual && (actual.nickname || actual.username);
      if (!name) throw new Error("未登录");
      if (loginLink) loginLink.classList.add("hidden");
      if (registerLink) registerLink.classList.add("hidden");
      userArea.classList.remove("hidden");
      userArea.replaceChildren();
      const greeting = document.createElement("span");
      greeting.textContent = `你好，${name}`;
      const logout = document.createElement("button");
      logout.type = "button";
      logout.textContent = "退出";
      logout.addEventListener("click", async () => {
        try { await request("/api/auth/logout", { method: "POST" }); } catch (_) {}
        window.location.href = "/cloud/house-price/index.html";
      });
      userArea.append(greeting, logout);
    } catch (_) {
      if (loginLink) loginLink.classList.remove("hidden");
      if (registerLink) registerLink.classList.remove("hidden");
      userArea.classList.add("hidden");
    }
  }
  function bindLoginForm() {
    const form = document.getElementById("loginForm");
    if (!form) return;
    form.addEventListener("submit", async event => {
      event.preventDefault();
      const username = form.username.value.trim();
      const password = form.password.value;
      setLoading(form, true, "登录账号 →");
      try {
        await request("/api/auth/login", { method: "POST", headers: jsonHeaders, body: JSON.stringify({ username, password }) });
        showMessage(form, "登录成功，正在进入 70 城房价指数…", "success");
        window.location.href = "/cloud/house-price/real-house-price.html";
      } catch (error) {
        showMessage(form, error.message || "登录失败，请检查账号和密码");
      } finally {
        setLoading(form, false, "登录账号 →");
      }
    });
  }
  function bindRegisterForm() {
    const form = document.getElementById("registerForm");
    if (!form) return;
    form.addEventListener("submit", async event => {
      event.preventDefault();
      const nickname = form.nickname.value.trim();
      const username = form.username.value.trim();
      const password = form.password.value;
      const confirmPassword = form.confirmPassword.value;
      if (password !== confirmPassword) {
        showMessage(form, "两次输入的密码不一致，请重新确认。");
        form.confirmPassword.focus();
        return;
      }
      if (password.length < 8) {
        showMessage(form, "密码至少需要 8 位。");
        return;
      }
      setLoading(form, true, "创建账号 →");
      try {
        const payload = { username, password };
        if (nickname) payload.nickname = nickname;
        await request("/api/auth/register", { method: "POST", headers: jsonHeaders, body: JSON.stringify(payload) });
        showMessage(form, "注册成功，请登录。", "success");
        window.setTimeout(() => { window.location.href = "/cloud/house-price/login.html"; }, 700);
      } catch (error) {
        showMessage(form, error.message || "注册失败，请稍后重试");
      } finally {
        setLoading(form, false, "创建账号 →");
      }
    });
  }
  window.HousePriceAuth = { refreshHeader, bindLoginForm, bindRegisterForm };
})();