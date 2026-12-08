import { CommonModule } from '@angular/common';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { Subject } from 'rxjs';
import { DaMongoService, QueryParameters, TableDescription, TableDescriptionImpl } from '../services/da-mongo.service';

import { DaFooterComponent } from './da-footer.component';

describe('DaFooterComponent', () => {
  let component: DaFooterComponent;
  let fixture: ComponentFixture<DaFooterComponent>;
  let mongo: {
    data: Subject<TableDescription>;
    getDecimalDigits: jasmine.Spy;
    getQueryParameters: jasmine.Spy;
    getTableData: jasmine.Spy;
    setDecimalDigits: jasmine.Spy;
  };

  function emitPage(querySize: number, pageSize: number, page = 1): void {
    const desc = new TableDescriptionImpl();
    desc.db = 'example';
    desc.table = 'sample';
    desc.fieldMap = {};
    desc.headers = [];
    desc.data = [];
    desc.dataSize = Math.min(querySize, pageSize);
    desc.querySize = querySize;
    desc.pageSize = pageSize;
    desc.page = page;
    mongo.data.next(desc);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    mongo = {
      data: new Subject<TableDescription>(),
      getDecimalDigits: jasmine.createSpy('getDecimalDigits').and.returnValue(2),
      getQueryParameters: jasmine.createSpy('getQueryParameters').and.returnValue(new QueryParameters()),
      getTableData: jasmine.createSpy('getTableData'),
      setDecimalDigits: jasmine.createSpy('setDecimalDigits')
    };

    await TestBed.configureTestingModule({
      imports: [CommonModule, FormsModule],
      declarations: [DaFooterComponent],
      providers: [{ provide: DaMongoService, useValue: mongo }]
    })
    .compileComponents();
  });

  beforeEach(() => {
    fixture = TestBed.createComponent(DaFooterComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('computes two pages for 51 results with pageSize 50 and allows paging to page 2', () => {
    emitPage(51, 50);
    expect(component.pageCount).toBe(2);

    component.page = 2;
    component.setPaging();

    expect(component.page).toBe(2);
    expect(mongo.getTableData).toHaveBeenCalledWith('example', 'sample', jasmine.objectContaining({
      page: 2,
      pageSize: 50
    }));
  });

  it('computes one page for 50 results with pageSize 50', () => {
    emitPage(50, 50);
    expect(component.pageCount).toBe(1);
  });

  it('keeps pageCount at one for empty results (0/50)', () => {
    emitPage(0, 50);
    expect(component.pageCount).toBe(1);
  });
});
