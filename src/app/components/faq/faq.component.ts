import { Component } from '@angular/core';

interface FaqItem {
  question: string;
  answer: string;
  open: boolean;
}

@Component({
  selector: 'app-faq',
  imports: [],
  templateUrl: './faq.component.html',
})
export class FaqComponent {
  faqs: FaqItem[] = [
    {
      question: $localize`:@@faqQ2:Дали треба да ги испринтам картите пред патување?`,
      answer: $localize`:@@faqA2:Не. Билетите купени на нашата страница покажете ги на телефон: возачот го скенира QR-кодот.`,
      open: false,
    },
    {
      question: $localize`:@@faqQ3:Кога треба да пристигнам на станица пред тргнување?`,
      answer: $localize`:@@faqA3:Најдобро е да пристигнете 15-20 минути пред тргнување.`,
      open: false,
    },
    {
      question: $localize`:@@faqQ4:Дали треба да платам дополнително за багаж?`,
      answer: $localize`:@@faqA4:Не, не треба да платите дополнително за багаж.`,
      open: false,
    },
    {
      question: $localize`:@@faqQ5:Како можам да купам карта?`,
      answer: $localize`:@@faqA5:Онлајн на нашата страница за меѓуградските поаѓања од Охрид, на шалтер на билетара или директно во автобусот доколку има слободно место. Во автобусот може да се купи само еднонасочна карта.`,
      open: false,
    },
    {
      question: $localize`:@@faqQ6:Каде застануваат автобусите?`,
      answer: $localize`:@@faqA6:Сите автобуси застануваат на главните градски станици. Во Скопје има уште две постојки пред главната станица, кои се означени во распоредот на самата страна.`,
      open: false,
    },
    {
      question: $localize`:@@faqQ7:Дали автобусите возат секој ден?`,
      answer: $localize`:@@faqA7:Да, сите автобуски линии возат секој ден.`,
      open: false,
    },
    {
      question: $localize`:@@faqQ8:Дали има студентски билети?`,
      answer: $localize`:@@faqA8:Да, за некои од линиите. Студентскиот билет е секогаш повратен, а цените ги гледате во пребарувачот на линии. При качување покажете индекс.`,
      open: false,
    },
    {
      question: $localize`:@@faqQ9:Дали има попусти за деца?`,
      answer: $localize`:@@faqA9:Да, за меѓунардоните линии. Деца од 4 до 10 годишна возраст имаат попуст од 50%.`,
      open: false,
    },
    {
      question: $localize`:@@faqQ10:Кои билети може да се купат на оваа страница?`,
      answer: $localize`:@@faqA10:Билети за меѓуградските поаѓања од Охрид, до 60 дена однапред и најдоцна 60 минути пред поаѓањето. Плаќате со картичка, а билетите со QR-код стигнуваат на е-пошта веднаш по плаќањето.`,
      open: false,
    },
    {
      question: $localize`:@@faqQ11:Како да вратам пари за билет купен онлајн?`,
      answer: $localize`:@@faqA11:Јавете ни се или пишете на info@galeb.mk со бројот на билетот. Ако ние го откажеме поаѓањето, ви ги враќаме сите пари на картичката. Повеќе има во правилата за враќање на пари.`,
      open: false,
    },
  ];

  toggle(index: number): void {
    this.faqs[index].open = !this.faqs[index].open;
  }
}
