// Mock in-app notifications (GET /me/notifications, /unread-count, POST /{id}/read, /read-all).
// In-memory per phone, seeded on first access; newest first; contract-shaped (target optional).
import { delay, http, HttpResponse } from "msw";
import type { components } from "@/shared/api/generated/schema";
import { currentUser } from "./auth";

type Notification = components["schemas"]["Notification"];

const API = "/api/v1";
const problem = (status: number, code: string, title: string) =>
  HttpResponse.json({ type: "about:blank", title, status, code }, { status });

let inboxes = new Map<string, Notification[]>();

export function resetMockNotifications() {
  inboxes = new Map();
}

const minutesAgo = (m: number) =>
  new Date(Date.now() - m * 60_000).toISOString();

function seed(): Notification[] {
  return [
    {
      id: "01JNOTIF000000000000000001",
      type: "ENQUIRY_RECEIVED",
      title: "New enquiry",
      body: "Asha enquired about 2 BHK flat in Gomti Nagar",
      read: false,
      createdAt: minutesAgo(5),
      target: { type: "LEAD", publicId: "01JLEAD0000000000000000001" },
    },
    {
      id: "01JNOTIF000000000000000002",
      type: "ENQUIRY_CONFIRMATION",
      title: "Enquiry sent",
      body: "Your enquiry about 3 BHK house in Balrampur was sent to the poster",
      read: true,
      createdAt: minutesAgo(120),
      readAt: minutesAgo(60),
      target: { type: "ENQUIRY", publicId: "01JENQUIRY0000000000000001" },
    },
  ];
}

function inboxOf(request: Request): Notification[] | null {
  const user = currentUser(request);
  if (!user) return null;
  const key = user.phone!;
  if (!inboxes.has(key)) inboxes.set(key, seed());
  return inboxes.get(key)!;
}

const markRead = (n: Notification) =>
  n.read ? n : { ...n, read: true, readAt: new Date().toISOString() };

export const notificationHandlers = [
  http.get(`${API}/me/notifications`, async ({ request }) => {
    await delay();
    const inbox = inboxOf(request);
    if (!inbox) return problem(401, "UNAUTHORIZED", "Login required");
    const sp = new URL(request.url).searchParams;
    const page = Number(sp.get("page") ?? 0);
    const size = Math.min(Number(sp.get("size") ?? 20), 50);
    const items =
      sp.get("unreadOnly") === "true" ? inbox.filter((n) => !n.read) : inbox;
    return HttpResponse.json({
      page,
      size,
      totalItems: items.length,
      totalPages: Math.ceil(items.length / size),
      items: items.slice(page * size, page * size + size),
    });
  }),

  http.get(`${API}/me/notifications/unread-count`, async ({ request }) => {
    await delay(100);
    const inbox = inboxOf(request);
    if (!inbox) return problem(401, "UNAUTHORIZED", "Login required");
    return HttpResponse.json({ count: inbox.filter((n) => !n.read).length });
  }),

  http.post(`${API}/me/notifications/read-all`, async ({ request }) => {
    await delay(100);
    const inbox = inboxOf(request);
    if (!inbox) return problem(401, "UNAUTHORIZED", "Login required");
    inboxes.set(currentUser(request)!.phone!, inbox.map(markRead));
    return new HttpResponse(null, { status: 204 });
  }),

  http.post(
    `${API}/me/notifications/:publicId/read`,
    async ({ request, params }) => {
      await delay(100);
      const inbox = inboxOf(request);
      if (!inbox) return problem(401, "UNAUTHORIZED", "Login required");
      if (!inbox.some((n) => n.id === params.publicId))
        return problem(404, "NOTIFICATION_NOT_FOUND", "Notification not found");
      inboxes.set(
        currentUser(request)!.phone!,
        inbox.map((n) => (n.id === params.publicId ? markRead(n) : n)),
      );
      return new HttpResponse(null, { status: 204 });
    },
  ),
];
