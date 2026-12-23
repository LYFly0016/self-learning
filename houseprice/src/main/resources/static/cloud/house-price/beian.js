(() => {
  const RECORDS = {
    cn: { code: "44030002021683", text: "粤公网安备44030002021683号" },
    com: { code: "44030002021684", text: "粤公网安备44030002021684号" }
  };
  const host = window.location.hostname.toLowerCase();
  const record = host === "cloudfly-dev.com" || host.endsWith(".cloudfly-dev.com")
    ? RECORDS.com
    : RECORDS.cn;

  document.querySelectorAll("[data-mps-link]").forEach(link => {
    link.href = "https://beian.mps.gov.cn/#/query/webSearch?code=" + record.code;
    const text = link.querySelector("[data-mps-text]");
    if (text) text.textContent = record.text;
  });
})();
