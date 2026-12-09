/** Local development: the API from `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` */
export const environment = {
  apiBaseUrl: 'http://localhost:8080',
  /** Empty: the dev API doesn't check Turnstile, so the checkout shows no widget */
  turnstileSiteKey: '',
};
