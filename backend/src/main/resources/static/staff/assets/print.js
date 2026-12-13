// Print buttons (inline handlers aren't allowed by the staff pages' content policy)
for (const button of document.querySelectorAll('[data-print]')) {
  button.hidden = false;
  button.addEventListener('click', () => window.print());
}
