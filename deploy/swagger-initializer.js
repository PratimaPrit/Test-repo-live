window.onload = () => {
  window.ui = SwaggerUIBundle({
    urls: [
      { name: "Identity", url: "/openapi/identity.json" },
      { name: "Orders and dispatch", url: "/openapi/fulfillment.json" },
      { name: "Payments", url: "/openapi/payment.json" },
      { name: "Rider locations", url: "/openapi/location.json" },
      { name: "Live tracking", url: "/openapi/tracking.json" },
      { name: "Customer support", url: "/openapi/support.json" }
    ],
    dom_id: "#swagger-ui",
    deepLinking: true,
    presets: [SwaggerUIBundle.presets.apis, SwaggerUIStandalonePreset],
    layout: "StandaloneLayout"
  });
};
