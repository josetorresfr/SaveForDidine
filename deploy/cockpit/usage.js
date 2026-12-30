/* The page of Cockpit: runs usage.sh as administrator and shows its answer. */
const at = (id) => document.getElementById(id);

function size(bytes) {
  const units = ["B", "KB", "MB", "GB", "TB"];
  let n = 0;
  while (bytes >= 1024 && n < units.length - 1) {
    bytes /= 1024;
    n++;
  }
  return `${n ? bytes.toFixed(1) : bytes} ${units[n]}`;
}

/* textContent only: names are typed by people */
function fill(body, rows) {
  body.replaceChildren(
    ...rows.map((cells) => {
      const row = document.createElement("tr");
      row.append(
        ...cells.map((text) => {
          const cell = document.createElement("td");
          cell.textContent = text;
          return cell;
        }),
      );
      return row;
    }),
  );
}

function show({ libraries, postgres, backups }) {
  const parts = [
    ["Images", libraries.images],
    ["Videos", libraries.videos],
    ["Previews", libraries.previews],
    ["Files being received or deleted", libraries.other],
    ["Databases (libraries and accounts)", postgres],
    ["Backups on this server", backups],
  ];
  at("total").textContent = size(parts.reduce((sum, [, bytes]) => sum + bytes, 0));
  fill(at("parts"), parts.map(([name, bytes]) => [name, size(bytes)]));
  fill(
    at("people"),
    libraries.people.map((p) => [p.username ?? p.id, p.items, size(p.images), size(p.videos), size(p.previews), size(p.total), size(p.trash)]),
  );
  at("disk").max = libraries.disk_size;
  at("disk").value = libraries.disk_size - libraries.disk_free;
  at("free").textContent = `${size(libraries.disk_free)} free of ${size(libraries.disk_size)} on the disk of the server`;
}

async function measure() {
  at("refresh").disabled = true;
  at("message").textContent = "Measuring…";
  try {
    show(JSON.parse(await cockpit.spawn(["/bin/bash", "/usr/local/share/cockpit/savefordidine/usage.sh"], { superuser: "require", err: "message" })));
    at("content").hidden = false;
    at("message").textContent = `Measured at ${new Date().toLocaleTimeString()}`;
  } catch (e) {
    at("content").hidden = true;
    at("message").textContent =
      e.problem === "access-denied"
        ? "Administrative access is needed: turn it on at the top of Cockpit, then refresh."
        : `The disk space could not be measured: ${e.message}`;
  }
  at("refresh").disabled = false;
}

/* The style chosen in Cockpit's own menu */
const system = matchMedia("(prefers-color-scheme: dark)");
function style() {
  const chosen = localStorage.getItem("shell:style") || "auto";
  document.documentElement.classList.toggle("dark", chosen === "dark" || (chosen === "auto" && system.matches));
}
addEventListener("storage", style);
addEventListener("cockpit-style", style);
system.addEventListener("change", style);
style();

at("refresh").addEventListener("click", measure);
cockpit.transport.wait(measure);
