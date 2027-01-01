const loginSection = document.querySelector("#admin-login");
const dashboard = document.querySelector("#admin-dashboard");

function adminApi(path, options = {}) {
  return fetch(path, {
    credentials: "same-origin",
    ...options,
    headers: {
      ...(options.body ? { "Content-Type": "application/json" } : {}),
      ...options.headers,
    },
  }).then(async (response) => {
    const data = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(data.error || "The request failed.");
    return data;
  });
}

function showLogin(error = "") {
  dashboard.classList.add("hidden");
  loginSection.classList.remove("hidden");
  document.querySelector("#admin-login-error").textContent = error;
}

function showDashboard() {
  loginSection.classList.add("hidden");
  dashboard.classList.remove("hidden");
  loadUsers();
  loadReports();
  loadResetRequests();
}

async function loadUsers() {
  const container = document.querySelector("#admin-users");
  container.replaceChildren();
  document.querySelector("#admin-error").textContent = "";
  try {
    const users = await adminApi("/api/admin/users");
    document.querySelector("#admin-user-count").textContent = users.length;
    for (const user of users) {
      const row = document.createElement("article");
      row.className = "admin-user";
      const identity = document.createElement("button");
      identity.className = "admin-user-select";
      identity.type = "button";
      const avatar = document.createElement("span");
      avatar.className = "avatar";
      avatar.textContent = user.nickname.trim().slice(0, 1).toUpperCase();
      const info = document.createElement("span");
      info.className = "admin-user-info";
      const name = document.createElement("strong");
      name.textContent = user.nickname;
      const id = document.createElement("span");
      id.textContent = user.online ? "Online now" : `@${user.username} · ${user.id}`;
      if (user.online) id.className = "admin-online";
      info.append(name, id);
      identity.append(avatar, info);
      identity.addEventListener("click", () => loadMessages(user));
      const action = document.createElement("button");
      action.className = `ban-button${user.banned ? " unban-button" : ""}`;
      action.type = "button";
      action.textContent = user.banned ? "Unban" : "Ban";
      action.addEventListener("click", () => setBanned(user, !user.banned));
      const notify = document.createElement("button");
      notify.className = "notify-button";
      notify.type = "button";
      notify.textContent = "Notify";
      notify.addEventListener("click", () => sendNotification(user));
      row.append(identity, notify, action);
      container.append(row);
    }
    if (users.length === 0) {
      const empty = document.createElement("div");
      empty.className = "admin-empty";
      empty.textContent = "No accounts yet.";
      container.append(empty);
    }
  } catch (error) {
    showLogin(error.message);
  }
}

async function loadMessages(user) {
  document.querySelector("#admin-message-title").textContent = `@${user.username}'s conversations`;
  document.querySelector("#admin-message-subtitle").textContent = user.id;
  const container = document.querySelector("#admin-messages");
  container.replaceChildren();
  try {
    const messages = await adminApi(`/api/admin/users/${encodeURIComponent(user.id)}/messages`);
    for (const message of messages) {
      const item = document.createElement("article");
      item.className = "admin-message";
      const heading = document.createElement("div");
      heading.className = "admin-message-meta";
      const sender = document.createElement("strong");
      sender.textContent = message.sender_nickname;
      const time = document.createElement("time");
      time.textContent = new Intl.DateTimeFormat(undefined, {
        dateStyle: "medium",
        timeStyle: "short",
      }).format(new Date(message.created_at));
      heading.append(sender, time);
      item.append(heading);

      if (message.kind === "image" && message.media_url) {
        const image = document.createElement("img");
        image.className = "message-media";
        image.src = message.media_url;
        image.alt = "Shared conversation image";
        item.append(image);
      } else if (message.kind === "voice" && message.media_url) {
        const audio = document.createElement("audio");
        audio.controls = true;
        audio.src = message.media_url;
        item.append(audio);
      } else {
        const body = document.createElement("p");
        body.textContent = message.body;
        item.append(body);
      }

      const remove = document.createElement("button");
      remove.className = "delete-message-button";
      remove.type = "button";
      remove.textContent = "Delete message";
      remove.addEventListener("click", () => deleteMessage(message.id, user));
      item.append(remove);
      container.append(item);
    }
    if (!messages.length) {
      const empty = document.createElement("div");
      empty.className = "admin-empty";
      empty.textContent = "This account has no messages yet.";
      container.append(empty);
    }
  } catch (error) {
    document.querySelector("#admin-error").textContent = error.message;
  }
}

async function loadReports() {
  const container = document.querySelector("#admin-reports");
  container.replaceChildren();
  try {
    const reports = await adminApi("/api/admin/reports");
    document.querySelector("#admin-report-count").textContent = reports.length;
    for (const report of reports) {
      const item = document.createElement("article");
      item.className = "admin-report";
      const meta = document.createElement("div");
      meta.className = "admin-report-meta";
      const title = document.createElement("strong");
      title.textContent = `@${report.reporter_username} reported @${report.reported_username}`;
      const status = document.createElement("span");
      status.className = `report-status report-${report.status}`;
      status.textContent = report.status;
      meta.append(title, status);
      const body = document.createElement("p");
      body.textContent = report.body;
      const reply = document.createElement("textarea");
      reply.rows = 2;
      reply.maxLength = 2000;
      reply.placeholder = "Reply to the reporter...";
      reply.value = report.admin_reply || "";
      const actionRow = document.createElement("div");
      actionRow.className = "report-actions";
      const replyButton = document.createElement("button");
      replyButton.type = "button";
      replyButton.className = "notify-button";
      replyButton.textContent = "Send reply";
      replyButton.addEventListener("click", () => updateReport(report.id, reply.value, "replied"));
      const closeButton = document.createElement("button");
      closeButton.type = "button";
      closeButton.className = "ban-button";
      closeButton.textContent = "Close";
      closeButton.addEventListener("click", () => updateReport(report.id, reply.value, "closed"));
      actionRow.append(replyButton, closeButton);
      item.append(meta, body, reply, actionRow);
      container.append(item);
    }
    if (!reports.length) {
      const empty = document.createElement("div");
      empty.className = "admin-empty";
      empty.textContent = "No user reports.";
      container.append(empty);
    }
  } catch (error) {
    document.querySelector("#admin-error").textContent = error.message;
  }
}

async function loadResetRequests() {
  const container = document.querySelector("#reset-requests");
  container.replaceChildren();
  try {
    const requests = await adminApi("/api/admin/password-reset-requests");
    document.querySelector("#reset-request-count").textContent =
      requests.filter((request) => request.status === "pending").length;
    for (const request of requests) {
      const card = document.createElement("article");
      card.className = "admin-report";
      const title = document.createElement("strong");
      title.textContent = `@${request.username} · ${request.nickname}`;
      const email = document.createElement("p");
      email.textContent = request.email_address && request.phone_number
        ? `Registered credentials: ${request.email_address} · ${request.phone_number}`
        : "Legacy account has no phone/email credentials on file; independently verify the request details.";
      const status = document.createElement("p");
      status.textContent = `Status: ${request.status}${request.used_at ? ` · Used ${new Date(request.used_at).toLocaleString()}` : ""}${request.status === "approved" && request.token_expires_at ? ` · Expires ${new Date(request.token_expires_at).toLocaleString()}` : ""}`;
      const details = document.createElement("p");
      details.textContent = `Request: ${request.recovery_email || "no email"} · ${request.recovery_phone || "no phone"}${request.details ? ` · ${request.details}` : ""}`;
      const created = document.createElement("p");
      created.textContent = `Submitted ${new Date(request.created_at).toLocaleString()}`;
      const actions = document.createElement("div");
      actions.className = "report-actions";
      if (request.status === "pending" || request.status === "expired") {
        const approve = document.createElement("button");
        approve.type = "button";
        approve.className = "notify-button";
        approve.textContent = "Generate 4-digit code";
        approve.addEventListener("click", () => approveResetRequest(request, card));
        const deny = document.createElement("button");
        deny.type = "button";
        deny.className = "ban-button";
        deny.textContent = "Deny";
        deny.addEventListener("click", () => denyResetRequest(request.id));
        actions.append(approve, deny);
      }
      card.append(title, email, status, details, created, actions);
      container.append(card);
    }
    if (!requests.length) {
      const empty = document.createElement("div");
      empty.className = "admin-empty";
      empty.textContent = "No password recovery requests.";
      container.append(empty);
    }
  } catch (error) {
    document.querySelector("#admin-error").textContent = error.message;
  }
}

async function approveResetRequest(request, card) {
  const confirmed = window.confirm("Have you verified this person using a trusted contact channel? The 4-digit code can be used to take over the account.");
  if (!confirmed) return;
  try {
    const result = await adminApi(`/api/admin/password-reset-requests/${encodeURIComponent(request.id)}/approve`, {
      method: "POST",
    });
    const target = document.createElement("strong");
    target.textContent = `Code for @${request.username} · ${request.nickname} (${request.recovery_email}, ${request.recovery_phone})`;
    const note = document.createElement("p");
    note.className = "reset-code-note";
    note.textContent = `${result.instruction} Expires in ${result.expiresInHours} hours.`;
    const code = document.createElement("input");
    code.readOnly = true;
    code.value = result.resetCode;
    code.setAttribute("aria-label", "Four-digit reset code to share after identity verification");
    const copy = document.createElement("button");
    copy.type = "button";
    copy.className = "notify-button";
    copy.textContent = "Copy one-time code";
    copy.addEventListener("click", async () => {
      try {
        await navigator.clipboard.writeText(code.value);
        copy.textContent = "Copied";
      } catch {
        code.select();
        document.execCommand("copy");
      }
    });
    card.replaceChildren(target, note, code, copy);
    const count = document.querySelector("#reset-request-count");
    count.textContent = Math.max(0, Number(count.textContent) - 1);
  } catch (error) {
    document.querySelector("#admin-error").textContent = error.message;
  }
}

async function denyResetRequest(requestId) {
  if (!window.confirm("Deny this password recovery request?")) return;
  try {
    await adminApi(`/api/admin/password-reset-requests/${encodeURIComponent(requestId)}`, {
      method: "PATCH",
      body: JSON.stringify({ status: "denied" }),
    });
    await loadResetRequests();
  } catch (error) {
    document.querySelector("#admin-error").textContent = error.message;
  }
}

async function updateReport(reportId, reply, status) {
  try {
    await adminApi(`/api/admin/reports/${encodeURIComponent(reportId)}`, {
      method: "PATCH",
      body: JSON.stringify({ reply, status }),
    });
    await loadReports();
  } catch (error) {
    document.querySelector("#admin-error").textContent = error.message;
  }
}

async function sendNotification(user) {
  const body = window.prompt(`Send a notice to @${user.username}:`);
  if (body === null) return;
  try {
    await adminApi(`/api/admin/users/${encodeURIComponent(user.id)}/notifications`, {
      method: "POST",
      body: JSON.stringify({ body }),
    });
    document.querySelector("#admin-error").textContent = "Notification sent.";
  } catch (error) {
    document.querySelector("#admin-error").textContent = error.message;
  }
}

async function deleteMessage(messageId, user) {
  if (!window.confirm("Permanently delete this message?")) return;
  try {
    await adminApi(`/api/admin/messages/${encodeURIComponent(messageId)}`, { method: "DELETE" });
    await loadMessages(user);
  } catch (error) {
    document.querySelector("#admin-error").textContent = error.message;
  }
}

async function setBanned(user, banned) {
  if (!window.confirm(`${banned ? "Ban" : "Unban"} @${user.username}?`)) return;
  try {
    await adminApi(`/api/admin/users/${encodeURIComponent(user.id)}/ban`, {
      method: "PATCH",
      body: JSON.stringify({ banned }),
    });
    await loadUsers();
  } catch (error) {
    document.querySelector("#admin-error").textContent = error.message;
  }
}

document.querySelector("#admin-login-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  const button = event.currentTarget.querySelector("button");
  button.disabled = true;
  document.querySelector("#admin-login-error").textContent = "";
  try {
    await adminApi("/api/admin/login", {
      method: "POST",
      body: JSON.stringify({
        phone: document.querySelector("#admin-phone").value,
        email: document.querySelector("#admin-email").value,
        key: document.querySelector("#admin-key").value,
      }),
    });
    showDashboard();
  } catch (error) {
    showLogin(error.message);
  } finally {
    button.disabled = false;
  }
});

document.querySelector("#admin-logout").addEventListener("click", async () => {
  try {
    await adminApi("/api/admin/logout", { method: "POST" });
    showLogin();
  } catch (error) {
    document.querySelector("#admin-error").textContent = error.message;
  }
});

adminApi("/api/admin/session")
  .then((session) => (session.authenticated ? showDashboard() : showLogin()))
  .catch((error) => showLogin(error.message));

async function loadSupport() {
  const rows = document.querySelector("#support-rows");
  try {
    const reports = await adminApi("/api/admin/support");
    document.querySelector("#support-count").textContent = reports.length;
    rows.replaceChildren(...reports.map((report) => {
      const row = document.createElement("tr");
      const cell = (content) => { const td = document.createElement("td"); td.append(content); row.append(td); };
      const status = document.createElement("select");
      for (const value of ["New", "In Progress", "Resolved"]) status.add(new Option(value, value, false, value === report.status));
      const reply = document.createElement("input");
      reply.value = report.reply || "";
      const assignee = document.createElement("input");
      assignee.value = report.assignee || "";
      assignee.placeholder = "Assigned to";
      const note = document.createElement("input");
      note.value = report.note || "";
      note.placeholder = "Internal note";
      const save = document.createElement("button");
      save.textContent = "Save";
      save.addEventListener("click", async () => {
        try {
          await adminApi(`/api/admin/support/${report.id}`, { method: "PATCH", body: JSON.stringify({ status: status.value, reply: reply.value, assignee: assignee.value, note: note.value }) });
          save.textContent = "Saved";
        } catch (error) {
          save.textContent = error.message;
        }
      });
      cell(`@${report.username}`); cell(report.category); cell(report.body); cell(status); cell(reply); cell(assignee); cell(note); cell(save);
      return row;
    }));
  } catch (error) {
    document.querySelector("#admin-error").textContent = error.message;
  }
}
document.querySelector("#support-refresh").addEventListener("click", loadSupport);

const auditButton = document.createElement("button");
auditButton.type = "button";
auditButton.textContent = "Show audit log";
const auditList = document.createElement("pre");
auditList.style.whiteSpace = "pre-wrap";
auditButton.addEventListener("click", async () => {
  try {
    const entries = await adminApi("/api/admin/audit");
    auditList.textContent = entries.map((e) => `${new Date(e.created_at).toLocaleString()}  ${e.action}  (${e.status})`).join("\n") || "No actions yet.";
  } catch (error) {
    auditList.textContent = error.message;
  }
});

const healthButton = document.createElement("button");
healthButton.type = "button";
healthButton.textContent = "System health";
const spacesButton = document.createElement("button");
spacesButton.type = "button";
spacesButton.textContent = "Groups and channels";
const panel = document.createElement("div");
healthButton.addEventListener("click", async () => {
  try {
    const health = await adminApi("/api/admin/health");
    const list = document.createElement("pre");
    list.textContent = Object.entries(health).map(([key, value]) => `${key.replaceAll("_", " ")}: ${value}`).join("\n");
    panel.replaceChildren(list);
  } catch (error) {
    panel.textContent = error.message;
  }
});
async function showSpaces() {
  try {
    const spaces = await adminApi("/api/admin/spaces");
    panel.replaceChildren(...spaces.map((space) => {
      const line = document.createElement("p");
      const button = document.createElement("button");
      button.type = "button";
      button.textContent = space.suspended ? "Restore" : "Suspend";
      button.addEventListener("click", async () => {
        if (!window.confirm(`${button.textContent} ${space.name}?`)) return;
        try {
          await adminApi(`/api/admin/spaces/${space.kind}/${space.id}`, { method: "PATCH", body: JSON.stringify({ suspended: !space.suspended }) });
          await showSpaces();
        } catch (error) {
          panel.textContent = error.message;
        }
      });
      line.append(`${space.kind}: ${space.name} (${space.members} members) `, button);
      return line;
    }));
  } catch (error) {
    panel.textContent = error.message;
  }
}
spacesButton.addEventListener("click", showSpaces);

// Section buttons: each one opens its own part of the panel.
(function buildSections() {
  const make = (tag, props = {}, ...children) => {
    const element = Object.assign(document.createElement(tag), props);
    element.append(...children);
    return element;
  };
  const error = document.querySelector("#admin-error");
  const panelOf = (selector) => document.querySelector(selector).closest("section");

  const planName = make("input", { placeholder: "Username" });
  const planTier = make("select");
  for (const [value, label] of [["elite", "ELITE Members ($5/month)"], ["grand", "Grand Access ($10/month)"],
    ["sponsor", "Grand Sponsor ($100/year)"], ["free", "Remove paid plan"]]) planTier.add(new Option(label, value));
  const planMonths = make("input", { type: "number", min: "1", max: "36", value: "1", title: "Months paid" });
  const planSave = make("button", { type: "button", textContent: "Save plan" });
  const planNote = make("p");
  const planList = make("div");
  async function loadPlans() {
    try {
      const members = await adminApi("/api/admin/plans");
      planList.replaceChildren(...members.map((member) => make("p", {
        textContent: `@${member.username} · ${member.tier} · until ${member.tier_until ? new Date(member.tier_until).toLocaleDateString() : "not set"}`,
      })));
      if (!members.length) planList.textContent = "No paid members yet.";
    } catch (problem) {
      planList.textContent = problem.message;
    }
  }
  planTier.addEventListener("change", () => { planMonths.value = planTier.value === "sponsor" ? "12" : "1"; });
  planSave.addEventListener("click", async () => {
    if (!window.confirm(`Save "${planTier.value}" for ${planName.value}? Confirm the payment first.`)) return;
    try {
      await adminApi("/api/admin/plan", { method: "PATCH", body: JSON.stringify({ username: planName.value, tier: planTier.value, months: Number(planMonths.value) }) });
      planNote.textContent = "Saved.";
      await loadPlans();
    } catch (problem) {
      planNote.textContent = problem.message;
    }
  });
  const plansView = make("section", { className: "admin-panel" }, make("h2", { textContent: "Plans and members" }),
    planName, planTier, planMonths, planSave, planNote, planList);

  const view = (title, ...parts) => make("section", { className: "admin-panel" }, make("h2", { textContent: title }), ...parts);
  const report = (target, problem) => { target.textContent = problem.message; };
  const button = (label, action) => {
    const element = make("button", { type: "button", textContent: label });
    element.addEventListener("click", action);
    return element;
  };

  // Upgrade requests
  const requestList = make("div");
  async function loadRequests() {
    try {
      const requests = await adminApi("/api/admin/plan-requests");
      requestList.replaceChildren(...requests.map((item) => {
        const line = make("p", { textContent: `@${item.username} · ${item.tier} · ${item.status} ` });
        if (item.status === "pending") {
          for (const [label, approve] of [["Approve (payment received)", true], ["Reject", false]]) {
            line.append(button(label, async () => {
              if (!window.confirm(`${label} for @${item.username}?`)) return;
              try {
                await adminApi(`/api/admin/plan-requests/${item.id}`, { method: "PATCH", body: JSON.stringify({ approve }) });
                await loadRequests();
              } catch (problem) { report(requestList, problem); }
            }));
          }
          line.append(button("Message", () => { chatName.value = item.username; openTitle("Assistant"); }));
        }
        return line;
      }));
      if (!requests.length) requestList.textContent = "No upgrade requests yet.";
    } catch (problem) { report(requestList, problem); }
  }

  // Assistant conversations
  const chatName = make("input", { placeholder: "Username" });
  const chatText = make("textarea", { placeholder: "Message", rows: 3 });
  const threads = make("div");
  const history = make("div");
  async function showThread(userId, username) {
    try {
      chatName.value = username;
      const messages = await adminApi(`/api/admin/assistant/${userId}`);
      history.replaceChildren(...messages.map((m) => make("p", { textContent: `${m.from_admin ? "You" : "@" + username}: ${m.body}` })));
    } catch (problem) { report(history, problem); }
  }
  async function loadThreads() {
    try {
      const list = await adminApi("/api/admin/assistant");
      threads.replaceChildren(...list.map((t) => button(`${["grand", "sponsor"].includes(t.tier) ? "⭐ " : ""}@${t.username}${t.unread ? ` (${t.unread} new)` : ""}`, () => showThread(t.id, t.username))));
      if (!list.length) threads.textContent = "No replies from users yet.";
    } catch (problem) { report(threads, problem); }
  }
  const chatSend = button("Send message", async () => {
    try {
      await adminApi("/api/admin/assistant", { method: "POST", body: JSON.stringify({ username: chatName.value, body: chatText.value }) });
      chatText.value = "";
      history.textContent = "Sent.";
    } catch (problem) { report(history, problem); }
  });

  // Announcement to everyone
  const newsText = make("textarea", { placeholder: "Announcement to all users", rows: 4 });
  const newsNote = make("p");
  const newsSend = button("Send to all users", async () => {
    if (!newsText.value.trim() || !window.confirm("Send this to every user? It can't be undone.")) return;
    newsSend.disabled = true;
    try {
      const result = await adminApi("/api/admin/broadcast", { method: "POST", body: JSON.stringify({ body: newsText.value }) });
      newsNote.textContent = `Sent to ${result.sent} users.`;
      newsText.value = "";
    } catch (problem) { report(newsNote, problem); }
    newsSend.disabled = false;
  });

  const requestsView = view("Upgrade requests", requestList);
  const assistantView = view("NUVORA Assistant", threads, history, chatName, chatText, chatSend);
  const newsView = view("Announcement", newsText, newsSend, newsNote);
  const openTitle = (title) => [...document.querySelectorAll(".admin-tabs button")].find((b) => b.textContent === title)?.click();

  const sections = [
    ["Upgrade requests", [requestsView], loadRequests],
    ["Assistant", [assistantView], loadThreads],
    ["Announcement", [newsView]],
    ["People", [document.querySelector(".admin-columns")]],
    ["User reports", [panelOf("#admin-reports")]],
    ["Problem reports", [panelOf("#support-rows")], () => loadSupport()],
    ["Password recovery", [panelOf("#reset-requests")]],
    ["Plans", [plansView], loadPlans],
    ["Groups & channels", [panel], () => showSpaces()],
    ["System health", [panel], () => healthButton.click()],
    ["Audit log", [auditList], () => auditButton.click()],
  ];
  const icons = {
    "Upgrade requests": "M12 2c4 2 6 6 5 11l3 3v4l-5-2H9l-5 2v-4l3-3C6 8 8 4 12 2zm0 6a2 2 0 100 4 2 2 0 000-4z",
    "Assistant": "M11 2h2v3h5a3 3 0 013 3v9a3 3 0 01-3 3H6a3 3 0 01-3-3V8a3 3 0 013-3h5zM8 11a2 2 0 100 4 2 2 0 000-4zm8 0a2 2 0 100 4 2 2 0 000-4z",
    "Announcement": "M3 10v4h4l8 5V5L7 10zM18 8a5 5 0 010 8z",
    "People": "M9 4a4 4 0 100 8 4 4 0 000-8zM1 20c0-4 4-6 8-6s8 2 8 6zM17 5a3 3 0 110 7 3 3 0 010-7zm1 9c3 0 5 2 5 6h-4c0-2-1-4-2-5z",
    "User reports": "M5 2h10l5 5v15H5zM8 11h9v2H8zm0 4h9v2H8z",
    "Problem reports": "M12 2l11 19H1zM11 9v6h2V9zm0 8v2h2v-2z",
    "Password recovery": "M7 10V7a5 5 0 0110 0v3h2v12H5V10zm2 0h6V7a3 3 0 00-6 0z",
    "Plans": "M3 18l-1-11 5 4 5-8 5 8 5-4-1 11zM3 20h18v2H3z",
    "Groups & channels": "M2 4h20v13H9l-7 5zM7 9v3h2V9zm4 0v3h2V9zm4 0v3h2V9z",
    "System health": "M12 21C5 15 2 12 2 8a5 5 0 0110-2 5 5 0 0110 2c0 4-3 7-10 13z",
    "Audit log": "M10 3a7 7 0 015.6 11.2l5.6 5.6-1.4 1.4-5.6-5.6A7 7 0 1110 3zm0 2a5 5 0 100 10 5 5 0 000-10z",
  };
  const notes = {
    "Upgrade requests": "View and manage requests", "Assistant": "Chat with your users", "Announcement": "Send official updates",
    "People": "Manage users and members", "User reports": "View detailed reports", "Problem reports": "Handle user issues",
    "Password recovery": "Reset user passwords", "Plans": "Manage paid plans", "Groups & channels": "Manage groups and channels",
    "System health": "Check platform status", "Audit log": "View admin actions",
  };
  const icon = (title) => {
    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    svg.setAttribute("viewBox", "0 0 24 24");
    const shape = document.createElementNS("http://www.w3.org/2000/svg", "path");
    shape.setAttribute("d", icons[title]);
    shape.setAttribute("fill-rule", "evenodd");
    svg.append(shape);
    return svg;
  };

  error.before(requestsView, assistantView, newsView, plansView, panel, auditList);
  const all = new Set(sections.flatMap(([, parts]) => parts));
  const stats = make("div", { className: "admin-stats" });
  const tiles = make("div", { className: "admin-tiles" });
  const pendingList = make("div");
  const pending = make("section", { className: "admin-panel" }, make("h2", { textContent: "Upgrade requests" }), pendingList);
  const home = [stats, tiles, pending, document.querySelector(".admin-disclosure")];
  const back = button("‹ Home", () => goHome());
  back.classList.add("admin-back");
  document.querySelector(".admin-disclosure").after(stats, tiles, pending);
  document.querySelector(".admin-heading").after(back);

  const openSection = (parts, load) => {
    all.forEach((part) => part.classList.toggle("hidden", !parts.includes(part)));
    home.forEach((part) => part.classList.add("hidden"));
    back.classList.remove("hidden");
    error.textContent = "";
    load?.();
    window.scrollTo(0, 0);
  };
  for (const [title, parts, load] of sections) {
    const tile = make("button", { type: "button", className: "admin-tile" });
    tile.append(icon(title), make("span", {}, make("strong", { textContent: title }), make("small", { textContent: notes[title] })), make("i", { textContent: "›" }));
    tile.addEventListener("click", () => openSection(parts, load));
    tiles.append(tile);
  }

  async function loadHome() {
    try {
      const health = await adminApi("/api/admin/health");
      stats.replaceChildren(...[["Total users", health.users, "violet"], ["Active today", health.active_today, "green"],
        ["Groups", health.groups, "blue"], ["Paid members", health.paid_members, "gold"]].map(([label, value, tone]) =>
        make("div", { className: `admin-stat ${tone}` }, make("small", { textContent: label }), make("strong", { textContent: Number(value).toLocaleString() }))));
      const requests = (await adminApi("/api/admin/plan-requests")).filter((item) => item.status === "pending");
      pendingList.replaceChildren(...requests.slice(0, 5).map((item) => {
        const line = make("p", { textContent: `@${item.username} asked for ${item.tier} ` });
        for (const [label, approve] of [["Approve", true], ["Reject", false]]) {
          const choice = button(label, async () => {
            if (!window.confirm(`${label} @${item.username}? Approve only after payment arrives.`)) return;
            try {
              await adminApi(`/api/admin/plan-requests/${item.id}`, { method: "PATCH", body: JSON.stringify({ approve }) });
              await loadHome();
            } catch (problem) { report(pendingList, problem); }
          });
          choice.classList.add(approve ? "approve" : "reject");
          line.append(choice);
        }
        return line;
      }));
      if (!requests.length) pendingList.textContent = "No pending upgrade requests.";
    } catch (problem) {
      // Before sign-in there is nothing to show.
      pendingList.textContent = problem.message;
    }
  }
  function goHome() {
    all.forEach((part) => part.classList.add("hidden"));
    home.forEach((part) => part.classList.remove("hidden"));
    back.classList.add("hidden");
    loadHome();
  }
  goHome();
  // Refresh the home figures as soon as the dashboard is unlocked.
  const dashboardElement = document.querySelector("#admin-dashboard");
  new MutationObserver(() => {
    if (!dashboardElement.classList.contains("hidden")) goHome();
  }).observe(dashboardElement, { attributes: true, attributeFilter: ["class"] });
})();
