import { Component, input, output } from '@angular/core';

@Component({
  selector: 'app-choice-picker',
  standalone: true,
  template: `
    <details #picker (focusout)="closeOnBlur($event, picker)" (keydown.escape)="close(picker, trigger, $event)">
      <summary #trigger (keydown.arrowdown)="focusOption($event, picker, 1)" (keydown.arrowup)="focusOption($event, picker, -1)">
        <span class="caption">{{ label() }}</span>
        <span class="value">{{ choices()[selected()] }}</span>
        <span class="chevron" aria-hidden="true"></span>
      </summary>
      <div class="choices" role="group" [attr.aria-label]="label()">
        @for (choice of choices(); track $index) {
          <button type="button" [attr.aria-pressed]="selected() === $index"
            (click)="change.emit($index); close(picker, trigger)"
            (keydown.arrowdown)="focusOption($event, picker, 1)"
            (keydown.arrowup)="focusOption($event, picker, -1)">
            {{ choice }}
          </button>
        }
      </div>
    </details>
  `,
  styleUrl: './choice-picker.component.css',
})
export class ChoicePickerComponent {
  readonly label = input.required<string>();
  readonly choices = input.required<readonly string[]>();
  readonly selected = input.required<number>();
  readonly change = output<number>();

  focusOption(event: Event, picker: HTMLDetailsElement, direction: number) {
    event.preventDefault();
    picker.open = true;
    const buttons = Array.from(picker.querySelectorAll<HTMLButtonElement>('button'));
    const focused = buttons.indexOf(document.activeElement as HTMLButtonElement);
    const next = focused < 0 ? this.selected() : (focused + direction + buttons.length) % buttons.length;
    buttons[next]?.focus();
  }

  close(picker: HTMLDetailsElement, trigger: HTMLElement, event?: Event) {
    if (!picker.open) return;
    event?.preventDefault();
    trigger.focus();
    picker.open = false;
  }

  closeOnBlur(event: FocusEvent, picker: HTMLDetailsElement) {
    if (!picker.contains(event.relatedTarget as Node | null)) picker.open = false;
  }
}
